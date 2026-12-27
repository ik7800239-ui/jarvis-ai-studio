package com.auto2d.studio;

import android.Manifest;
import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.telecom.TelecomManager;
import android.util.Base64;
import android.view.KeyEvent;
import android.widget.Toast;
import com.example.jarvis.R;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Always-on JARVIS Core Foreground Service inside Jarvis App (com.example.jarvis):
 * - Floating Arc-Reactor HUD & System Digital Assistant entry point
 * - Free Non-Stop Live Voice Call loop (SpeechRecognizer + slow Hindi/English TTS)
 * - Speakerphone Outgoing / Incoming Call helper
 * - Accessibility UI automation (Tap, Swipe, Type, Screen Read)
 * - Persistent WebSocket Bridge to Termux jarvis-core + AntiGravity CLI (agy)
 * - Seamless delegation into Auto2D Auto-Upload & 2D/3D Studio workflows
 */
public class JarvisForegroundService extends Service {

    public static final String ACTION_SHOW_OVERLAY = "com.example.jarvis.SHOW_OVERLAY";
    public static final String ACTION_SHOW_ORB_ONLY = "com.example.jarvis.SHOW_ORB_ONLY";
    public static final String ACTION_SHOW_LIVE_PREVIEW = "com.example.jarvis.SHOW_LIVE_PREVIEW";
    public static final String ACTION_HIDE_OVERLAY = "com.example.jarvis.HIDE_OVERLAY";
    public static final String ACTION_ASSISTANT_TRIGGER = "com.example.jarvis.ASSISTANT_TRIGGER";
    public static final String ACTION_START_LIVE_CALL = "com.example.jarvis.START_LIVE_CALL";
    public static final String ACTION_STOP_LIVE_CALL = "com.example.jarvis.STOP_LIVE_CALL";
    public static final String ACTION_TOGGLE_CALL_MUTE = "com.example.jarvis.TOGGLE_CALL_MUTE";
    public static final String ACTION_TOGGLE_SPEAKER = "com.example.jarvis.TOGGLE_SPEAKER";
    public static final String ACTION_TOGGLE_WAKE_WORD = "com.example.jarvis.TOGGLE_WAKE_WORD";
    public static final String ACTION_SEND_LIVE_TEXT = "com.example.jarvis.SEND_LIVE_TEXT";
    public static final String ACTION_PUSH_TO_TALK = "com.example.jarvis.PUSH_TO_TALK";
    public static final String ACTION_SWITCH_LIVE_VOICE = "com.example.jarvis.SWITCH_LIVE_VOICE";
    public static final String ACTION_PHONE_STATE_EVENT = "com.example.jarvis.PHONE_STATE_EVENT";
    public static final String ACTION_GAME_START = "com.example.jarvis.GAME_START";
    public static final String ACTION_GAME_STOP = "com.example.jarvis.GAME_STOP";
    public static final String ACTION_UPDATE_URL = "com.example.jarvis.UPDATE_URL";
    public static final String ACTION_SYNC_PREFS = "com.example.jarvis.SYNC_PREFS";
    public static final String ACTION_ENTER_BANK_SAFE_MODE = "com.example.jarvis.ENTER_BANK_SAFE_MODE";
    public static final String ACTION_EXIT_BANK_SAFE_MODE = "com.example.jarvis.EXIT_BANK_SAFE_MODE";
    public static final String ACTION_RESTORE_OVERLAY_FROM_BANK = "com.example.jarvis.RESTORE_OVERLAY_FROM_BANK";
    public static final String ACTION_SAFE_LAUNCH_BANK_APP = "com.example.jarvis.SAFE_LAUNCH_BANK_APP";
    public static final String ACTION_MEDIA_PROJECTION_RESULT = "com.example.jarvis.MEDIA_PROJECTION_RESULT";
    public static final String ACTION_SHUTDOWN_JARVIS = "com.example.jarvis.SHUTDOWN_JARVIS";
    public static final String ACTION_SHUTDOWN_FOR_BANK_APP = "com.example.jarvis.SHUTDOWN_FOR_BANK_APP";
    public static final String ACTION_POWER_ON_JARVIS = "com.example.jarvis.POWER_ON_JARVIS";
    public static final String ACTION_SET_DIRECT_AGY_MODE = "com.example.jarvis.SET_DIRECT_AGY_MODE";
    public static final String ACTION_SET_ALWAYS_WATCH_SCREEN = "com.example.jarvis.SET_ALWAYS_WATCH_SCREEN";
    public static final String ACTION_START_TURBO_SCREEN_WATCH = "com.example.jarvis.START_TURBO_SCREEN_WATCH";
    public static final String ACTION_SWITCH_JARVIS_ACCOUNT = "com.example.jarvis.SWITCH_JARVIS_ACCOUNT";
    public static final String ACTION_START_LIVE_VIDEO_CALL = "com.example.jarvis.START_LIVE_VIDEO_CALL";
    public static final String ACTION_TOGGLE_CAMERA_VIDEO = "com.example.jarvis.TOGGLE_CAMERA_VIDEO";
    public static final String ACTION_FLIP_CAMERA_VIDEO = "com.example.jarvis.FLIP_CAMERA_VIDEO";
    public static final String ACTION_STOP_CAMERA_VIDEO = "com.example.jarvis.STOP_CAMERA_VIDEO";
    public static final String ACTION_SPEAK_EXTERNAL = "com.example.jarvis.SPEAK_EXTERNAL";

    private static final String CHANNEL_ID = "jarvis_godmode_channel";
    private static final String BANK_CHANNEL_ID = "jarvis_bank_shield_channel";
    private static final int NOTIF_ID = 1001;
    private static final int BANK_NOTIF_ID = 1002;

    private static volatile JarvisForegroundService instance;
    private static volatile byte[] latestAssistScreenshotJpeg;
    private static volatile long latestAssistScreenshotAtMs = 0L;
    private static volatile boolean voiceSessionVisible = false;
    private static final CopyOnWriteArrayList<UiListener> uiListeners = new CopyOnWriteArrayList<>();

    public interface UiListener {
        void onBridgeConnectionChanged(boolean connected);
        void onServerEvent(JSONObject event);
        void onVoiceStatusChanged(String status);
        void onLiveCallChanged(boolean active, boolean muted, boolean speaker, String role, String text);
        void onReactorStateChanged(ArcReactorView.State state);
        default void onLiveAudioLevel(float inAmp, float outAmp) {}
        default void onLiveEngineInfo(String engine, String detail) {}
        default void onLiveStreamText(String role, String text, boolean isInterim, boolean isFinalTurn) {}
        default void onCameraFrame(String dataUri, boolean active, boolean front) {}
    }

    public static void addUiListener(UiListener l) {
        if (l != null && !uiListeners.contains(l)) uiListeners.add(l);
    }

    public static void removeUiListener(UiListener l) {
        uiListeners.remove(l);
    }

    public static boolean isServiceRunning() {
        return instance != null;
    }

    public static void shutdownFromApp(Context ctx) {
        if (ctx != null) {
            new StudioPrefs(ctx).setJarvisEnabled(false);
        }
        JarvisForegroundService svc = instance;
        if (svc != null) {
            svc.mainHandler.post(svc::shutdownJarvisCompletely);
            return;
        }
        if (ctx != null) {
            try {
                NotificationManager nm = ctx.getSystemService(NotificationManager.class);
                if (nm != null) {
                    nm.cancel(NOTIF_ID);
                    nm.cancel(BANK_NOTIF_ID);
                }
            } catch (Exception ignored) {}
            try { ctx.stopService(new Intent(ctx, JarvisForegroundService.class)); } catch (Exception ignored) {}
            OAuthManager.notifyAuthChanged(ctx);
        }
    }

    public static boolean isBridgeConnected() {
        return instance != null && instance.bridgeClient != null && instance.bridgeClient.isConnected();
    }

    public static void reconnectBridgeIfRunning() {
        JarvisForegroundService svc = instance;
        if (svc == null || svc.bridgeClient == null || svc.prefs == null) return;
        if (!svc.bridgeClient.isConnected()) {
            svc.bridgeClient.setServerUrl(svc.prefs.getTermuxWsUrl());
            svc.bridgeClient.start();
        }
    }

    public static boolean isOverlayShowing() {
        return instance != null && instance.overlayHud != null && instance.overlayHud.isAnyOverlayAttached();
    }

    public static boolean isScreenStreamActive() {
        return instance != null && (instance.mediaProjectionActive
                || (instance.screenStream != null && instance.screenStream.isStreaming()));
    }

    public static boolean isWakeWordActive() {
        return instance != null && instance.wakeWordManager != null && instance.wakeWordManager.isWakeEnabled();
    }

    public static boolean isLiveCallActive() {
        return instance != null && instance.liveCallActive;
    }

    public static boolean isCameraVideoActive() {
        return instance != null && instance.cameraVideoActive;
    }

    public static boolean isFrontCameraActive() {
        return instance != null && instance.cameraFrontFacing;
    }

    public static byte[] getLatestCameraJpeg() {
        return (instance != null && instance.cameraVideoActive && instance.cameraStreamer != null)
                ? instance.cameraStreamer.getLatestJpeg()
                : null;
    }

    public static boolean isSpeakerOn() {
        return instance != null && instance.speakerActive;
    }

    public static boolean isAgyLoginPending() {
        return instance != null && instance.agyLoginPending;
    }

    public static void setVoiceSessionVisible(boolean visible) {
        voiceSessionVisible = visible;
    }

    public static void setLatestAssistScreenshot(byte[] jpeg) {
        latestAssistScreenshotJpeg = jpeg;
        latestAssistScreenshotAtMs = (jpeg != null && jpeg.length > 0) ? System.currentTimeMillis() : 0L;
        if (jpeg != null && instance != null && instance.geminiLiveClient != null && instance.geminiLiveClient.isRunning()) {
            instance.geminiLiveClient.sendVideoFrame(jpeg);
        }
    }

    public static byte[] getRecentAssistScreenshot(long maxAgeMs) {
        byte[] s = latestAssistScreenshotJpeg;
        if (s != null && s.length > 0 && (System.currentTimeMillis() - latestAssistScreenshotAtMs) <= maxAgeMs) {
            return s;
        }
        return null;
    }

    public static byte[] grabLiveScreenJpeg(int maxDim, int quality) {
        JarvisForegroundService svc = instance;
        if (svc == null) return getRecentAssistScreenshot(25000L);
        if (svc.prefs != null && svc.prefs.isBankSafePaused()) return null;
        if (svc.screenStream != null && svc.screenStream.isStreaming()) {
            byte[] fast = svc.screenStream.grabFastJpeg(maxDim, quality);
            if (fast != null && fast.length > 0) return fast;
        }
        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
        if (acc != null && Build.VERSION.SDK_INT >= 30) {
            JarvisAccessibilityService.ScreenShotData shot = acc.captureScreenshotJpeg(maxDim, quality);
            if (shot.success && shot.jpegBytes != null && shot.jpegBytes.length > 0) {
                return shot.jpegBytes;
            }
        }
        return getRecentAssistScreenshot(25000L);
    }

    public static void onBankAppForegrounded(String pkg, boolean isBankApp) {
        JarvisForegroundService svc = instance;
        if (svc == null) return;
        if (isBankApp) {
            if (svc.overlayHud != null) svc.overlayHud.hideTemporarilyForBank();
            if (svc.prefs != null && svc.prefs.isAutoBankShieldEnabled() && !svc.prefs.isBankSafePaused()) {
                svc.enterBankSafeMode(pkg, true);
            }
        } else {
            if (svc.overlayHud != null && svc.prefs != null && !svc.prefs.isBankSafePaused()) {
                svc.overlayHud.restoreAfterBank();
            }
        }
    }

    public static void onAutoBankShieldTriggered(String pkg) {
        JarvisForegroundService svc = instance;
        if (svc != null) {
            svc.enterBankSafeMode(pkg, true);
        }
    }

    public static void markAgyLoginCompleted(String email) {
        if (instance == null) return;
        instance.agyLoginPending = false;
        if (instance.prefs != null) instance.prefs.setAntiGravityConnected(true);
        try {
            JSONObject ev = new JSONObject().put("type", "agy_login_done")
                    .put("email", email == null ? "" : email);
            if (instance.overlayHud != null) instance.overlayHud.handleServerEvent(ev);
            for (UiListener l : uiListeners) instance.mainHandler.post(() -> l.onServerEvent(ev));
        } catch (Exception ignored) {}
        instance.speakHindiOrEn("एंटीग्रेविटी साइन-इन सफलतापूर्वक पूरा हो गया!", "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
    }

    public static boolean trySubmitClipboardOAuthCode(String clipText) {
        if (instance == null || !instance.agyLoginPending || clipText == null) return false;
        String code = extractOAuthCodeFromText(clipText);
        if (code.isEmpty() || code.equals(instance.lastSubmittedOAuthCode)) return false;
        instance.lastSubmittedOAuthCode = code;
        instance.rpcExecutor.execute(() -> {
            JSONObject res = instance.submitAgyAuthCodeToTermux(instance.prefs.getTermuxHttpUrl(), code);
            if (res.optBoolean("success", false)) {
                markAgyLoginCompleted(res.optString("email", ""));
            } else {
                instance.lastSubmittedOAuthCode = "";
            }
        });
        return true;
    }

    public static boolean isGamePlaying() {
        return instance != null && instance.gameAgent != null && instance.gameAgent.isPlaying();
    }

    public static String getGameStatusText() {
        return (instance != null && instance.gameAgent != null) ? instance.gameAgent.getStatusText() : "Idle";
    }

    public static JSONObject runGameControlAction(String action, String game, String goal) {
        if (instance == null) {
            try { return new JSONObject().put("success", false).put("error", "Jarvis service not running"); }
            catch (Exception e) { return new JSONObject(); }
        }
        return instance.handleGameControlTool(action, game, goal);
    }

    public static void pushNotificationToServer(JSONObject notification) {
        if (instance == null || instance.bridgeClient == null || !instance.bridgeClient.isConnected()) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "device_notification");
            msg.put("notification", notification);
            instance.bridgeClient.sendText(msg.toString());
        } catch (Exception ignored) {}
    }

    public static void sendToAntiGravity(String prompt, boolean autoRebuildApk) {
        sendToAntiGravity(prompt, "", "", "", "", false, autoRebuildApk);
    }

    public static void sendToAntiGravity(String prompt, String agent, String cwd, boolean autoRebuildApk) {
        sendToAntiGravity(prompt, agent, cwd, "", "", false, autoRebuildApk);
    }

    public static void sendToAntiGravity(String prompt, String agent, String cwd, String model, String effort, boolean newSession, boolean autoRebuildApk) {
        if (instance == null || prompt == null || prompt.trim().isEmpty()) return;
        instance.dispatchAntiGravityInternal(
                prompt.trim(),
                agent == null ? "" : agent.trim(),
                cwd == null ? "" : cwd.trim(),
                model == null ? "" : model.trim(),
                effort == null ? "" : effort.trim(),
                newSession,
                autoRebuildApk);
    }

    private void dispatchAntiGravityInternal(String prompt, String agent, String cwd, String model, String effort, boolean newSession, boolean autoRebuildApk) {
        if (overlayHud != null) overlayHud.appendUserPrompt("🪐 AGY: " + prompt);
        rpcExecutor.execute(() -> wakeAndDispatchAntiGravity("run", prompt, agent, cwd, autoRebuildApk, "", model, effort, newSession));
    }

    private JSONObject wakeAndDispatchAntiGravity(String action, String prompt, String agent, String cwd, boolean autoRebuildApk) {
        return wakeAndDispatchAntiGravity(action, prompt, agent, cwd, autoRebuildApk, "", "", "", false);
    }

    private JSONObject wakeAndDispatchAntiGravity(String action, String prompt, String agent, String cwd, boolean autoRebuildApk, String account) {
        return wakeAndDispatchAntiGravity(action, prompt, agent, cwd, autoRebuildApk, account, "", "", false, true);
    }

    private JSONObject wakeAndDispatchAntiGravity(String action, String prompt, String agent, String cwd, boolean autoRebuildApk, String account, String model, String effort, boolean newSession) {
        return wakeAndDispatchAntiGravity(action, prompt, agent, cwd, autoRebuildApk, account, model, effort, newSession, false);
    }

    private JSONObject wakeAndDispatchAntiGravity(String action, String prompt, String agent, String cwd, boolean autoRebuildApk, String account, String model, String effort, boolean newSession, boolean preferSyncVoice) {
        JSONObject out = new JSONObject();
        PowerManager.WakeLock wl = acquireShortWakeLock("Jarvis:Agy", 120000L);
        try {
            String baseUrl = prefs.getTermuxHttpUrl();
            boolean online = isBridgeConnected();
            if (!online) {
                HttpJson.Resp health = HttpJson.get(baseUrl + "/api/health", null, 900);
                online = (health != null && health.ok);
            }
            syncGeminiKeyToTermuxAsync();

            if (!online) {
                // Step 1: Try Termux RUN_COMMAND Intent cleanly (if standalone Termux exists)
                tryStartTermuxDaemonIntent();
                for (int i = 0; i < 4; i++) {
                    Thread.sleep(350);
                    HttpJson.Resp health = HttpJson.get(baseUrl + "/api/health", null, 900);
                    if (health != null && health.ok) { online = true; break; }
                }
            }

            if (!online) {
                // Step 2: Copy start command & wake ai.antigem (or Termux) directly via Accessibility
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Jarvis", "cd ~/projects/jarvis-core && bash daemon.sh start"));
                } catch (Exception ignored) {}

                String forwarded = autoWakeAntiGemWithPrompt(action, prompt);
                for (int i = 0; i < 4; i++) {
                    Thread.sleep(450);
                    HttpJson.Resp health = HttpJson.get(baseUrl + "/api/health", null, 900);
                    if (health != null && health.ok) { online = true; break; }
                }
                if (!online) {
                    return out.put("success", forwarded != null)
                            .put("message", forwarded != null ? forwarded
                                    : "AntiGem खोला है—अगर AntiGravity ऑफलाइन है तो एक बार Accessibility ऑन रखें ताकि Jarvis खुद कमांड भेज दे।");
                }
            }

            if ("status".equals(action)) {
                HttpJson.Resp sr = HttpJson.get(baseUrl + "/api/antigravity/status", null, 6000);
                return (sr.ok && sr.body != null) ? new JSONObject(sr.body) : err("AntiGravity status check failed");
            }

            if ("list_accounts".equals(action) || "accounts".equals(action)) {
                HttpJson.Resp ar = HttpJson.get(baseUrl + "/api/antigravity/accounts", null, 6000);
                return (ar.ok && ar.body != null) ? new JSONObject(ar.body) : err("Accounts list unavailable");
            }

            if ("switch_account".equals(action) || "switch".equals(action)) {
                JSONObject swBody = new JSONObject();
                if (account != null && !account.isEmpty()) swBody.put("accountId", account);
                else if (prompt != null && !prompt.isEmpty()) swBody.put("accountId", prompt);
                HttpJson.Resp sr = HttpJson.postJson(baseUrl + "/api/antigravity/accounts/switch", null, swBody.toString(), 10000);
                if (sr.ok && sr.body != null) {
                    JSONObject so = new JSONObject(sr.body);
                    if (so.optBoolean("success", false)) {
                        prefs.setAntiGravityConnected(true);
                        return out.put("success", true).put("message",
                                "🔄 AntiGravity अकाउंट स्विच हो गया: " + so.optString("email", account));
                    }
                    return out.put("success", false).put("error", so.optString("error", "Account switch failed"));
                }
                return err("Account switch request failed: " + sr.error);
            }

            boolean isAddAccount = "add_account".equals(action) || "add".equals(action);
            if (isAddAccount || "enable_or_login".equals(action) || "enable".equals(action) || "login".equals(action)) {
                JSONObject loginReq = new JSONObject().put("addAccount", isAddAccount);
                HttpJson.Resp lr = HttpJson.postJson(baseUrl + "/api/antigravity/login", null, loginReq.toString(), 22000);
                if (lr.ok && lr.body != null) {
                    JSONObject lo = new JSONObject(lr.body);
                    if (!isAddAccount && lo.optBoolean("alreadyConnected", false)) {
                        markAgyLoginCompleted(lo.optString("email", ""));
                        return out.put("success", true).put("message", "✅ AntiGravity पहले से ऑन और लॉग-इन है!");
                    }
                    String url = lo.optString("loginUrl", "").trim();
                    if (!url.isEmpty()) {
                        agyLoginPending = true;
                        lastSubmittedOAuthCode = "";
                        mainHandler.post(() -> {
                            try {
                                Intent u = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                u.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(u);
                            } catch (Exception ignored) {}
                        });
                        startAgyOAuthAutoWatcher(baseUrl);
                        return out.put("success", true).put("message",
                                isAddAccount
                                        ? "➕ नया Google अकाउंट जोड़ने के लिए Chrome खोल दिया है—लॉगिन होते ही ऑटो-कनेक्ट हो जाएगा!"
                                        : "🔑 Chrome में AntiGravity Google Sign-In खोल दिया है—Allow करते ही कोड अपने-आप सबमिट होकर ✅ पूरा हो जाएगा!");
                    }
                    return out.put("success", false).put("error", lo.optString("error", "Login URL failed"));
                }
                return err("Login request failed: " + lr.error);
            }

            String useModel = (model != null && !model.isEmpty()) ? model : prefs.getAgyModel();
            String useEffort = (effort != null && !effort.isEmpty()) ? effort : prefs.getAgyEffort();
            if (!preferSyncVoice && bridgeClient != null && bridgeClient.isConnected()) {
                JSONObject msg = new JSONObject();
                msg.put("type", "agy_run");
                msg.put("prompt", prompt);
                if (agent != null && !agent.isEmpty()) msg.put("agent", agent);
                if (cwd != null && !cwd.isEmpty()) msg.put("cwd", cwd);
                msg.put("model", useModel);
                msg.put("effort", useEffort);
                if (newSession) msg.put("newSession", true);
                msg.put("autoRebuildApk", autoRebuildApk);
                bridgeClient.sendText(msg.toString());
                return out.put("success", true).put("message",
                        "⚡ AntiGravity (" + useModel + ") को भेज दिया: " + prompt);
            }

            JSONObject req = new JSONObject()
                    .put("prompt", prompt)
                    .put("model", useModel)
                    .put("effort", useEffort)
                    .put("newSession", newSession)
                    .put("autoRebuildApk", autoRebuildApk)
                    .put("voiceMode", preferSyncVoice)
                    .put("voiceSync", preferSyncVoice);
            if (agent != null && !agent.isEmpty()) req.put("agent", agent);
            if (cwd != null && !cwd.isEmpty()) req.put("cwd", cwd);
            String gKey = prefs.getGeminiKey().trim();
            if (!gKey.isEmpty()) {
                req.put("geminiApiKey", gKey).put("geminiModel", prefs.getGeminiModel());
            }
            String endpoint = preferSyncVoice ? "/api/antigravity/voice-chat" : "/api/antigravity/run";
            HttpJson.Resp r = HttpJson.postJson(baseUrl + endpoint, null, req.toString(), 180000);
            JSONObject ev = (r.ok && r.body != null) ? new JSONObject(r.body)
                    : new JSONObject().put("success", false).put("content", "AntiGravity त्रुटि: " + r.error);
            String fullContent = ev.optString("content", "AntiGravity completed");
            String spokenContent = ev.optString("spokenContent", "");
            if (spokenContent.isEmpty()) spokenContent = cleanSpeechText(fullContent, 2800);
            if (!preferSyncVoice) {
                ev.put("type", "agy_preview");
                handleIncomingServerMessage(ev.toString());
            } else if (overlayHud != null && !fullContent.isEmpty()) {
                overlayHud.appendJarvisReply("🪐 AGY: " + cleanSpeechText(fullContent, 600));
            }
            return out.put("success", ev.optBoolean("success", false))
                    .put("content", fullContent)
                    .put("spokenContent", spokenContent)
                    .put("message", spokenContent.isEmpty() ? fullContent : spokenContent);
        } catch (Exception e) {
            return err("AntiGravity dispatch error: " + e.getMessage());
        } finally {
            releaseWakeLock(wl);
        }
    }

    private PowerManager.WakeLock acquireShortWakeLock(String tag, long timeoutMs) {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag);
                wl.setReferenceCounted(false);
                wl.acquire(timeoutMs);
                return wl;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static void releaseWakeLock(PowerManager.WakeLock wl) {
        try {
            if (wl != null && wl.isHeld()) wl.release();
        } catch (Exception ignored) {}
    }

    public static String extractOAuthCodeFromText(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        try {
            Matcher urlCode = Pattern.compile("[?&]code=([^&\\s\"'<>]+)").matcher(raw);
            if (urlCode.find()) {
                String decoded = Uri.decode(urlCode.group(1)).trim();
                if (decoded.length() >= 18) return decoded;
            }
            Matcher gCode = Pattern.compile("\\b(4/[0-9A-Za-z_\\-]{18,})").matcher(raw);
            if (gCode.find()) {
                return gCode.group(1).trim();
            }
        } catch (Exception ignored) {}
        return "";
    }

    private JSONObject submitAgyAuthCodeToTermux(String baseUrl, String code) {
        try {
            HttpJson.Resp r = HttpJson.postJson(baseUrl + "/api/antigravity/submit-code", null,
                    new JSONObject().put("code", code).toString(), 25000);
            if (r.ok && r.body != null) return new JSONObject(r.body);
            return err("Code submit failed: " + r.error);
        } catch (Exception e) {
            return err("Code submit exception: " + e.getMessage());
        }
    }

    private void startAgyOAuthAutoWatcher(String baseUrl) {
        final int myGen = agyWatcherGen.incrementAndGet();
        rpcExecutor.execute(() -> {
            try {
                boolean tappedCopyOnce = false;
                for (int i = 0; i < 65 && agyLoginPending && myGen == agyWatcherGen.get(); i++) {
                    Thread.sleep(1800);
                    if (!agyLoginPending || myGen != agyWatcherGen.get()) return;

                    // 1. Check if Termux agy finished automatically via localhost redirect
                    try {
                        HttpJson.Resp stR = HttpJson.get(baseUrl + "/api/antigravity/status", null, 2500);
                        if (stR.ok && stR.body != null) {
                            JSONObject so = new JSONObject(stR.body);
                            if (so.optBoolean("connected", false) && !so.optBoolean("loginInProgress", false)) {
                                markAgyLoginCompleted(so.optString("email", ""));
                                bringJarvisToFront(so.optString("email", ""));
                                return;
                            }
                        }
                    } catch (Exception ignored) {}

                    // 2. Inspect Chrome accessibility tree for oauth-callback / 4/... auth code
                    JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                    if (acc == null) continue;
                    JSONObject screen = acc.readScreen(34);
                    JSONArray nodes = screen.optJSONArray("nodes");
                    if (nodes == null) continue;

                    String foundCode = "";
                    boolean onCallbackPage = false;
                    for (int n = 0; n < nodes.length(); n++) {
                        JSONObject item = nodes.optJSONObject(n);
                        if (item == null) continue;
                        String t = item.optString("text", "");
                        String d = item.optString("desc", "");
                        String combined = (t + " " + d).trim();
                        String cLow = combined.toLowerCase(Locale.US);
                        if (cLow.contains("antigravity.google/oauth-callback")
                                || cLow.contains("authorization code")
                                || cLow.contains("successfully signed in")
                                || cLow.contains("sign-in completed")) {
                            onCallbackPage = true;
                        }
                        if (foundCode.isEmpty()) {
                            String extracted = extractOAuthCodeFromText(combined);
                            if (!extracted.isEmpty()) foundCode = extracted;
                        }
                    }

                    if (!foundCode.isEmpty() && !foundCode.equals(lastSubmittedOAuthCode)) {
                        lastSubmittedOAuthCode = foundCode;
                        JSONObject sub = submitAgyAuthCodeToTermux(baseUrl, foundCode);
                        if (sub.optBoolean("success", false)) {
                            markAgyLoginCompleted(sub.optString("email", ""));
                            bringJarvisToFront(sub.optString("email", ""));
                            return;
                        }
                        lastSubmittedOAuthCode = "";
                    } else if (onCallbackPage && !tappedCopyOnce) {
                        tappedCopyOnce = true;
                        acc.performAction(new JSONObject().put("action", "tap").put("text", "Copy"));
                        Thread.sleep(600);
                        // Bring Jarvis forward so MainActivity.onWindowFocusChanged immediately reads clipboard & submits
                        bringJarvisToFront("");
                    }
                }
            } catch (Exception ignored) {}
        });
    }

    private void bringJarvisToFront(String completedEmail) {
        mainHandler.post(() -> {
            try {
                Intent bi = new Intent(JarvisForegroundService.this, MainActivity.class);
                bi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                if (completedEmail != null && !completedEmail.isEmpty()) {
                    bi.putExtra("agy_completed_email", completedEmail);
                }
                startActivity(bi);
            } catch (Exception ignored) {}
        });
    }

    private void tryStartTermuxDaemonIntent() {
        tryStartTermuxDaemonIntentCompat(this);
    }

    public static void tryStartTermuxDaemonIntentCompat(Context ctx) {
        if (ctx == null) return;
        try {
            PackageManager pm = ctx.getPackageManager();
            boolean hasTermux = false;
            try {
                pm.getPackageInfo("com.termux", 0);
                hasTermux = true;
            } catch (Exception ignored) {}
            if (!hasTermux) return;
            Intent i = new Intent("com.termux.RUN_COMMAND");
            i.setClassName("com.termux", "com.termux.app.RunCommandService");
            i.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash");
            i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"-c", "cd ~/projects/jarvis-core && bash daemon.sh start"});
            i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) {}
    }

    public static String resolveActiveCoreUrlOrWake(Context ctx, boolean wakeIfDown) {
        if (ctx == null) return "";
        StudioPrefs p = new StudioPrefs(ctx);
        String configured = p.getTermuxHttpUrl().replaceAll("/+$", "");
        java.util.LinkedHashSet<String> cands = new java.util.LinkedHashSet<>();
        if (!configured.isEmpty()) cands.add(configured);
        cands.add("http://127.0.0.1:8080");
        cands.add("http://localhost:8080");

        for (String base : cands) {
            HttpJson.Resp h = HttpJson.get(base + "/api/health", null, 1400);
            if (h.ok && h.body != null && h.body.contains("\"ok\":true")) {
                if (!base.equals(configured)) {
                    p.setTermuxHttpUrl(base);
                }
                reconnectBridgeIfRunning();
                return base;
            }
        }
        if (wakeIfDown) {
            tryStartTermuxDaemonIntentCompat(ctx);
            try { Thread.sleep(1700); } catch (InterruptedException ignored) {}
            for (String base : cands) {
                HttpJson.Resp h = HttpJson.get(base + "/api/health", null, 1500);
                if (h.ok && h.body != null && h.body.contains("\"ok\":true")) {
                    if (!base.equals(configured)) p.setTermuxHttpUrl(base);
                    reconnectBridgeIfRunning();
                    return base;
                }
            }
        }
        return "";
    }

    private String autoWakeAntiGemWithPrompt(String action, String prompt) {
        try {
            PackageManager pm = getPackageManager();
            Intent launch = pm.getLaunchIntentForPackage("ai.antigem");
            String pkgTarget = "ai.antigem";
            if (launch == null) {
                launch = pm.getLaunchIntentForPackage("com.termux");
                pkgTarget = "com.termux";
            }
            if (launch == null) return null;
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);

            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
            if (acc == null) {
                return pkgTarget + " ऐप खोल दिया है (ऑटो कमांड टाइप करने के लिए Accessibility ऑन रखें)।";
            }
            Thread.sleep(1500);
            String cmdToType = "com.termux".equals(pkgTarget)
                    ? "cd ~/projects/jarvis-core && bash daemon.sh start"
                    : ("enable_or_login".equals(action) || prompt == null || prompt.trim().isEmpty()
                        ? "cd ~/projects/jarvis-core && bash daemon.sh start"
                        : prompt.trim());

            // Check if a Terminal button or input box exists in AntiGem
            JSONObject typed = execAccAction(new JSONObject()
                    .put("action", "type_text")
                    .put("text", cmdToType)
                    .put("submit", true));
            if (typed.optBoolean("success", false)) {
                return "🚀 " + pkgTarget + " अपने-आप खोलकर सीधे कमांड भेज दी गई है: " + cmdToType;
            }
            return pkgTarget + " ऐप खोल दिया है—चैट बॉक्स में कमांड पेस्ट करके चलाएँ (कॉपी हो चुकी है)।";
        } catch (Exception e) {
            return null;
        }
    }

    public static void runVoiceCommandText(String cmd) {
        if (instance != null && cmd != null && !cmd.trim().isEmpty()) {
            instance.processPromptAsync(cmd.trim(), false);
        }
    }

    public static final String ACTION_CODER_RESULT = "com.example.jarvis.ACTION_CODER_RESULT";
    public static final String JARVIS_OS_PKG = "com.israil.jarvisos";
    public static final String ACTION_JARVIS_OS_CODER_TASK = "com.israil.jarvisos.ACTION_RUN_CODER_TASK";

    private final BroadcastReceiver coderResultReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !ACTION_CODER_RESULT.equals(intent.getAction())) return;
            String reply = intent.getStringExtra("reply");
            boolean ok = intent.getBooleanExtra("ok", false);
            String model = intent.getStringExtra("model");
            if (reply == null || reply.trim().isEmpty()) return;
            String tag = (ok ? "💻 JarvisOS" : "⚠️ JarvisOS")
                    + (model != null && !model.isEmpty() ? (" (" + model + ")") : "") + ": ";
            String spoken = cleanSpeechText(reply, 1200);
            if (overlayHud != null) {
                overlayHud.appendJarvisReply(tag + cleanSpeechText(reply, 650));
            }
            try {
                JSONObject ev = new JSONObject()
                        .put("type", "agy_preview")
                        .put("content", tag + reply);
                for (UiListener l : uiListeners) mainHandler.post(() -> l.onServerEvent(ev));
            } catch (Exception ignored) {}
            if (ok && !spoken.isEmpty() && !liveCallActive) {
                speakHindiOrEn("भाई JarvisOS कोडर ने काम पूरा कर दिया: " + spoken, "jarvis_coder_tts", TextToSpeech.QUEUE_ADD);
            }
        }
    };

    private StudioPrefs prefs;
    private JarvisBridgeClient bridgeClient;
    private JarvisOverlayHud overlayHud;
    private JarvisWakeWordManager wakeWordManager;
    private GeminiLiveClient geminiLiveClient;
    private JarvisGameAgent gameAgent;
    private JarvisScreenStream screenStream;
    private volatile boolean mediaProjectionActive = false;
    private volatile boolean micPausedByBankMode = false;
    private volatile long lastProjPromptAtMs = 0L;
    private final ExecutorService rpcExecutor = Executors.newCachedThreadPool();
    private final ExecutorService ttsExecutor = Executors.newSingleThreadExecutor();
    private volatile String lastSyncedGeminiSig = "";
    private volatile String lastUiGoalHint = "";
    private volatile long lastUiGoalAtMs = 0L;
    private volatile boolean screenWatchRunning = false;
    private volatile Thread screenWatchThread = null;
    private final Object screenWatchLock = new Object();
    private volatile boolean watchKeepMediaProjection = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private volatile boolean liveCallActive = false;
    private volatile boolean speakerActive = true;
    private volatile boolean lastInPhoneCallMode = false;
    private volatile boolean inCarrierCall = false;
    private volatile boolean carrierRinging = false;
    private volatile boolean lastCallWasIncoming = false;
    private volatile boolean callAutoJoined = false;
    private volatile boolean callAssistDismissedByUser = false;
    private volatile boolean userSpeakerOverrideOff = false;
    private volatile String lastIncomingNumber = "";
    private CameraVisionStreamer cameraStreamer;
    private volatile boolean cameraVideoActive = false;
    private volatile boolean cameraFrontFacing = false;
    private volatile long lastCameraToLiveAtMs = 0L;
    private volatile boolean ttsPulseActive = false;
    private volatile String activeFinalTtsUtteranceId = "";
    private volatile String activeLiveEngine = "local";
    private volatile String activeLiveModel = "";
    private volatile ArcReactorView.State currentReactorState = ArcReactorView.State.IDLE;
    private volatile String pendingCallMessage = "";
    private volatile String pendingCallTarget = "";
    private volatile long pendingCallAtMs = 0L;
    private volatile boolean agyLoginPending = false;
    private volatile String lastSubmittedOAuthCode = "";
    private final java.util.concurrent.atomic.AtomicInteger agyWatcherGen = new java.util.concurrent.atomic.AtomicInteger(0);
    private volatile String lastBankPkg = "";
    private volatile long bankEnteredAtMs = 0L;
    private volatile int bankExitMissingStreak = 0;
    private volatile boolean bankRestoreOpenedThisCycle = false;
    private volatile boolean accDropNotifShown = false;
    private volatile long lastAccAutoToastMs = 0L;
    private static final int ACC_RESTORE_NOTIF_ID = 1003;

    private final Runnable bankExitWatcherRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                if (prefs == null || !prefs.isBankSafePaused()) return;
                long now = System.currentTimeMillis();
                if (now - bankEnteredAtMs >= 3200L) {
                    boolean keyguardLocked = false;
                    try {
                        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
                        keyguardLocked = km != null && km.isKeyguardLocked();
                    } catch (Exception ignored) {}
                    if (!keyguardLocked) {
                        String fg = detectForegroundPackageCompat();
                        if (!fg.isEmpty()
                                && !JarvisAccessibilityService.isBankingOrPaymentPackage(fg)
                                && !fg.equals("com.android.systemui")
                                && !fg.contains("inputmethod")
                                && !fg.contains("honeyboard")
                                && !fg.contains("gboard")
                                && !fg.contains("settings")) {
                            bankExitMissingStreak++;
                            if (bankExitMissingStreak >= 2 || getPackageName().equals(fg)) {
                                exitBankSafeMode(true);
                                return;
                            }
                        } else if (JarvisAccessibilityService.isBankingOrPaymentPackage(fg)) {
                            bankExitMissingStreak = 0;
                        }
                    }
                }
                mainHandler.postDelayed(this, 1800L);
            } catch (Exception ignored) {}
        }
    };

    private final Runnable dailyWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                if (prefs != null && DailyUploadJobService.shouldRunDailyUploadNow(prefs)) {
                    String today = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
                    prefs.setLastAutoUploadDate(today);
                    Intent ap = new Intent(JarvisForegroundService.this, AutoPilotService.class);
                    ap.putExtra("auto_upload", true);
                    ap.putExtra("from_alarm", true);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(ap);
                    else startService(ap);
                }
            } catch (Exception ignored) {}
            mainHandler.postDelayed(this, 60_000L);
        }
    };

    private final Runnable accAutoGuardRunnable = new Runnable() {
        @Override
        public void run() {
            try {
                if (prefs != null && prefs.isJarvisEnabled() && !prefs.isBankSafePaused()
                        && prefs.isKeepAccessibilityAutoOn() && prefs.isAutoRestoreAccOnBankExit()) {
                    boolean active = JarvisAccessibilityService.isSystemAccessibilityActive(JarvisForegroundService.this);
                    if (active) {
                        accDropNotifShown = false;
                        cancelAccRestoreNotification();
                    } else {
                        String fg = detectForegroundPackageCompat();
                        if (JarvisAccessibilityService.isBankingOrPaymentPackage(fg)) {
                            if (prefs.isAutoBankShieldEnabled()) {
                                enterBankSafeMode(fg, true);
                            }
                        } else if (fg.isEmpty() || !fg.contains("settings")) {
                            if (trySilentRestoreAccessibility(JarvisForegroundService.this)) {
                                accDropNotifShown = false;
                                cancelAccRestoreNotification();
                                OAuthManager.notifyAuthChanged(JarvisForegroundService.this);
                                long now = System.currentTimeMillis();
                                if (now - lastAccAutoToastMs > 20_000L) {
                                    lastAccAutoToastMs = now;
                                    mainHandler.post(() -> Toast.makeText(JarvisForegroundService.this,
                                            "⚡ Jarvis Accessibility ऑटो-Restore हो गई!", Toast.LENGTH_SHORT).show());
                                }
                            } else if (!accDropNotifShown) {
                                accDropNotifShown = true;
                                postAccRestoreNotification();
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
            mainHandler.postDelayed(this, 12_000L);
        }
    };

    private final Runnable ttsPulseRunnable = new Runnable() {
        @Override
        public void run() {
            if (!ttsPulseActive || !liveCallActive) {
                if (liveCallActive && (geminiLiveClient == null || !geminiLiveClient.isRunning())) {
                    notifyLiveAudioLevels(0f, 0f);
                }
                return;
            }
            double phase = (System.currentTimeMillis() % 700) / 700.0 * Math.PI * 2.0;
            float wave = (float) (0.28 + 0.48 * Math.abs(Math.sin(phase) * Math.cos(phase * 1.7)));
            notifyLiveAudioLevels(0f, wave);
            mainHandler.postDelayed(this, 45);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = new StudioPrefs(this);
        createNotificationChannel();
        startForegroundSafe(prefs.isJarvisEnabled() && prefs.isWakeWordEnabled());
        initTts();
        mainHandler.postDelayed(dailyWatchdogRunnable, 12_000L);
        mainHandler.postDelayed(accAutoGuardRunnable, 8_000L);
        try {
            IntentFilter fCoder = new IntentFilter(ACTION_CODER_RESULT);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(coderResultReceiver, fCoder, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(coderResultReceiver, fCoder);
            }
        } catch (Exception ignored) {}
        if (prefs.isBankSafePaused()) {
            if (bankEnteredAtMs <= 0L) bankEnteredAtMs = System.currentTimeMillis();
            mainHandler.postDelayed(bankExitWatcherRunnable, 2200L);
        }

        overlayHud = new JarvisOverlayHud(this, new JarvisOverlayHud.HostActions() {
            @Override
            public void onVoiceRequested() {
                startForegroundSafe(true);
                if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                    geminiLiveClient.setMuted(false);
                    notifyLiveCallState("status", "✨ Live HD सुन रहा हूँ — बोलें!");
                    return;
                }
                stopActiveGeminiLive();
                setReactorState(ArcReactorView.State.LISTENING);
                if (wakeWordManager != null) {
                    wakeWordManager.setMuted(false);
                    if (prefs != null && prefs.isOrbAlwaysListening()) {
                        wakeWordManager.setContinuousCallMode(true);
                    }
                    wakeWordManager.triggerActiveCommand();
                }
            }

            @Override
            public void onToggleCallRequested() {
                if (carrierRinging) {
                    answerPhoneCallWithSpeaker();
                    return;
                }
                if (liveCallActive) stopLiveCall();
                else startLiveCall(inCarrierCall);
            }

            @Override
            public void onCommandSubmitted(String command) {
                processPromptAsync(command, false);
            }

            @Override
            public void onClearRequested() {
                if (bridgeClient != null && bridgeClient.isConnected()) {
                    try { bridgeClient.sendText(new JSONObject().put("type", "clear").toString()); } catch (Exception ignored) {}
                }
            }

            @Override
            public boolean onToggleMuteRequested() {
                boolean next = !prefs.isVoiceMuted();
                prefs.setVoiceMuted(next);
                if (next) {
                    stopCameraVideoInternal();
        NeuralTtsEngine.stopLivePlayback();
                    if (tts != null) tts.stop();
                }
                return next;
            }

            @Override
            public void onStopGameRequested() {
                if (gameAgent != null) {
                    gameAgent.stop("यूज़र ने STOP दबाकर गेम रोका।");
                }
                stopScreenStreamAndDropFgs();
            }

            @Override
            public void onBankSafeModeRequested() {
                enterBankSafeMode("manual", false);
            }

            @Override
            public void onSafeBankAppRequested(String pkgOrName) {
                launchBankAppSafely(pkgOrName);
            }
        });
        overlayHud.setMutedVisual(prefs.isVoiceMuted());

        screenStream = new JarvisScreenStream(this);
        gameAgent = new JarvisGameAgent(this, prefs, new JarvisGameAgent.HostBridge() {
            @Override
            public void onGameStateChanged(boolean active, String gameName, String statusText) {
                if (overlayHud != null) overlayHud.setGameMode(active, statusText);
                if (!active && !watchKeepMediaProjection) stopScreenStreamAndDropFgs();
                OAuthManager.notifyAuthChanged(JarvisForegroundService.this);
                try {
                    JSONObject ev = new JSONObject()
                            .put("type", "game_state")
                            .put("playing", active)
                            .put("game", gameName == null ? "" : gameName)
                            .put("status", statusText == null ? "" : statusText);
                    for (UiListener l : uiListeners) mainHandler.post(() -> l.onServerEvent(ev));
                } catch (Exception ignored) {}
            }

            @Override
            public void onGameSpeak(String speech) {
                if (speech == null || speech.trim().isEmpty()) return;
                if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                    notifyLiveCallState("bot", "🎮 " + speech);
                } else {
                    speakHindiOrEn(speech, "jarvis_game_tts", TextToSpeech.QUEUE_FLUSH);
                }
            }

            @Override
            public void onGameLog(String line) {
                if (overlayHud != null) overlayHud.appendLogLine(line);
            }

            @Override
            public void onFrameCaptured(byte[] jpegBytes) {
                if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                    geminiLiveClient.sendVideoFrame(jpegBytes);
                }
            }

            @Override
            public void onShooterStreamNeeded(String gameName, String goal) {
                long now = System.currentTimeMillis();
                if (screenStream != null && !screenStream.isStreaming() && (now - lastProjPromptAtMs) > 30000L) {
                    lastProjPromptAtMs = now;
                    mainHandler.post(() -> {
                        try {
                            Intent pi = new Intent(JarvisForegroundService.this, ScreenCaptureActivity.class);
                            pi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            pi.putExtra("game", gameName == null ? "" : gameName);
                            pi.putExtra("goal", goal == null ? "" : goal);
                            startActivity(pi);
                        } catch (Exception ignored) {}
                    });
                }
            }
        });
        gameAgent.setScreenStream(screenStream);

        wakeWordManager = new JarvisWakeWordManager(this, new JarvisWakeWordManager.Callback() {
            @Override
            public void onWakeWordHeardPartial() {
                // Deliberately do NOT open any overlay popup on shaky partial ASR hypotheses.
            }

            @Override
            public void onWakeCommandAborted() {
                mainHandler.post(() -> {
                    setReactorState(ArcReactorView.State.IDLE);
                    if (!voiceSessionVisible && !liveCallActive && overlayHud != null) {
                        overlayHud.minimizePreview();
                    }
                });
            }

            @Override
            public void onWakeWordDetected() {
                mainHandler.post(() -> {
                    setReactorState(ArcReactorView.State.LISTENING);
                    if (!voiceSessionVisible && !liveCallActive && Settings.canDrawOverlays(JarvisForegroundService.this)) {
                        overlayHud.showAssistantPopup(false, "✨ बोलिए — पूरा सुन रहा हूँ...");
                    }
                    notifyLiveCallState("status", "✨ बोलिए — पूरा सुन रहा हूँ...");
                });
            }

            @Override
            public void onCommandRecognized(String command) {
                mainHandler.post(() -> {
                    String cmdLow = command == null ? "" : command.trim().toLowerCase(Locale.US);
                    if (cmdLow.contains("mic band") || cmdLow.contains("always listening band")
                            || cmdLow.contains("stop listening") || cmdLow.contains("bye jarvis")
                            || cmdLow.equals("chup") || cmdLow.contains("बंद करो माइक")) {
                        if (wakeWordManager != null) wakeWordManager.setContinuousCallMode(false);
                        setReactorState(ArcReactorView.State.IDLE);
                        if (overlayHud != null) overlayHud.updateVoiceStatus("⏸️ Mic Muted");
                        if (!liveCallActive) startForegroundSafe(false);
                        return;
                    }
                    notifyLiveCallState("user", command);
                    if (!voiceSessionVisible && !liveCallActive && Settings.canDrawOverlays(JarvisForegroundService.this)) {
                        overlayHud.showAssistantPopup(false, "⚡ प्रोसेस हो रहा है...");
                        overlayHud.appendUserPrompt(command);
                    }
                    processPromptAsync(command, true);
                });
            }

            @Override
            public void onVoiceStateChanged(String status) {
                if (overlayHud != null) overlayHud.updateVoiceStatus(status);
                if (status != null && status.contains("सुन रहा")) {
                    setReactorState(ArcReactorView.State.LISTENING);
                }
                for (UiListener l : uiListeners) {
                    mainHandler.post(() -> l.onVoiceStatusChanged(status));
                }
            }

            @Override
            public void onPartialSpeech(String partial) {
                notifyLiveCallState("partial", partial);
                if (overlayHud != null && overlayHud.isShowing() && partial != null && !partial.trim().isEmpty()) {
                    overlayHud.updateVoiceStatus("🗣️ " + partial.trim());
                }
            }

            @Override
            public void onAudioLevel(float inputLevel) {
                if (geminiLiveClient == null || !geminiLiveClient.isRunning()) {
                    notifyLiveAudioLevels(inputLevel, ttsPulseActive ? 0.45f : 0f);
                }
            }
        });
        wakeWordManager.setLanguage("en".equals(prefs.getLang()) ? "en-IN" : "hi-IN");
        wakeWordManager.setWakePhraseMode(prefs.getWakePhraseMode());
        if (prefs.isJarvisEnabled() && prefs.isWakeWordEnabled()) {
            wakeWordManager.setWakeWordEnabled(true);
        }

        bridgeClient = new JarvisBridgeClient(prefs.getTermuxWsUrl(), new JarvisBridgeClient.Listener() {
            @Override
            public void onConnected() {
                registerDeviceWithServer();
                notifyConnectionChanged(true);
            }

            @Override
            public void onMessage(String text) {
                handleIncomingServerMessage(text);
            }

            @Override
            public void onDisconnected(String reason) {
                notifyConnectionChanged(false);
            }
        });
        if (prefs.isJarvisEnabled()) {
            bridgeClient.start();
        }
        rpcExecutor.execute(this::syncCoreDeployKeysSync);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = (intent != null && intent.getAction() != null) ? intent.getAction() : "";
        if (ACTION_SHUTDOWN_JARVIS.equals(action)) {
            shutdownJarvisCompletely();
            return START_NOT_STICKY;
        }
        if (ACTION_SHUTDOWN_FOR_BANK_APP.equals(action)) {
            try { startForegroundSafe(false); } catch (Exception ignored) {}
            String targetPkg = intent != null ? intent.getStringExtra("pkg") : "";
            shutdownAndLaunchBankApp(targetPkg);
            return START_NOT_STICKY;
        }
        if (ACTION_SAFE_LAUNCH_BANK_APP.equals(action) && prefs != null && !prefs.isJarvisEnabled()) {
            try { startForegroundSafe(false); } catch (Exception ignored) {}
            String targetPkg = intent != null ? intent.getStringExtra("pkg") : "";
            launchBankAppWhileOff(targetPkg);
            return START_NOT_STICKY;
        }

        boolean explicitTurnOn = ACTION_POWER_ON_JARVIS.equals(action)
                || ACTION_ASSISTANT_TRIGGER.equals(action)
                || ACTION_START_LIVE_CALL.equals(action)
                || ACTION_SHOW_OVERLAY.equals(action)
                || ACTION_SHOW_ORB_ONLY.equals(action)
                || ACTION_SHOW_LIVE_PREVIEW.equals(action)
                || ACTION_START_LIVE_VIDEO_CALL.equals(action)
                || ACTION_EXIT_BANK_SAFE_MODE.equals(action)
                || ACTION_RESTORE_OVERLAY_FROM_BANK.equals(action)
                || ACTION_GAME_START.equals(action)
                || ACTION_SPEAK_EXTERNAL.equals(action)
                || (ACTION_TOGGLE_WAKE_WORD.equals(action) && intent.getBooleanExtra("enabled", false));

        if (explicitTurnOn) {
            prefs.setJarvisEnabled(true);
            if (bridgeClient != null) bridgeClient.start();
            if (ACTION_POWER_ON_JARVIS.equals(action)) {
                startForegroundSafe(prefs.isWakeWordEnabled() || liveCallActive);
                if (prefs.isWakeWordEnabled() && wakeWordManager != null) {
                    wakeWordManager.setWakeWordEnabled(true);
                }
                notifyConnectionChanged(isBridgeConnected());
                OAuthManager.notifyAuthChanged(this);
            }
        } else if (!prefs.isJarvisEnabled()) {
            shutdownJarvisCompletely();
            return START_NOT_STICKY;
        }

        if (!action.isEmpty()) {
            switch (action) {
                case ACTION_SHOW_OVERLAY:
                case ACTION_SHOW_ORB_ONLY:
                case ACTION_SHOW_LIVE_PREVIEW:
                    voiceSessionVisible = false;
                    prefs.setBankSafePaused(false);
                    if (overlayHud != null) overlayHud.clearBankSuppressionAndShowOrb();
                    cancelBankSafeNotification();
                    if (prefs.isOrbAlwaysListening()
                            && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            && wakeWordManager != null) {
                        startForegroundSafe(true);
                        wakeWordManager.setLanguage("en".equals(prefs.getLang()) ? "en-IN" : "hi-IN");
                        wakeWordManager.setMuted(false);
                        wakeWordManager.setContinuousCallMode(true);
                        setReactorState(ArcReactorView.State.LISTENING);
                        if (overlayHud != null) overlayHud.updateVoiceStatus("🎙️ Always Listening ON — बोलो भाई!");
                    }
                    break;
                case ACTION_HIDE_OVERLAY:
                    if (!liveCallActive && wakeWordManager != null) {
                        wakeWordManager.setContinuousCallMode(false);
                    }
                    overlayHud.hideAll();
                    if (!liveCallActive && !prefs.isWakeWordEnabled()) startForegroundSafe(false);
                    break;
                case ACTION_ENTER_BANK_SAFE_MODE:
                    enterBankSafeMode("manual", false);
                    break;
                case ACTION_EXIT_BANK_SAFE_MODE:
                case ACTION_RESTORE_OVERLAY_FROM_BANK:
                    exitBankSafeMode(ACTION_EXIT_BANK_SAFE_MODE.equals(action));
                    break;
                case ACTION_SAFE_LAUNCH_BANK_APP:
                    launchBankAppSafely(intent.getStringExtra("pkg"));
                    break;
                case ACTION_MEDIA_PROJECTION_RESULT: {
                    int rc = intent.getIntExtra("result_code", android.app.Activity.RESULT_CANCELED);
                    Intent rdata = intent.getParcelableExtra("result_data");
                    String g = intent.getStringExtra("game");
                    if (rc == android.app.Activity.RESULT_OK && rdata != null && screenStream != null) {
                        mediaProjectionActive = true;
                        watchKeepMediaProjection = "__watch_only__".equals(g);
                        startForegroundSafe(prefs.isWakeWordEnabled() || liveCallActive);
                        if (!screenStream.startCapture(rc, rdata)) {
                            stopScreenStreamAndDropFgs();
                        } else {
                            if (overlayHud != null) {
                                overlayHud.appendLogLine(watchKeepMediaProjection
                                        ? "👁️ 20 FPS Turbo Screen Watch चालू!"
                                        : "⚡ 20 FPS Turbo Screen Stream सक्रिय!");
                            }
                            if (prefs.isAlwaysWatchScreen() && liveCallActive && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                                startContinuousScreenWatch();
                            }
                        }
                    }
                    if (g != null && !g.isEmpty() && !"__watch_only__".equals(g)) {
                        rpcExecutor.execute(() -> {
                            try { Thread.sleep(250); launchAppByTarget(g); } catch (Exception ignored) {}
                        });
                    }
                    break;
                }
                case ACTION_ASSISTANT_TRIGGER: {
                    boolean fromSession = intent.getBooleanExtra("from_voice_session", false);
                    boolean wantContinuousLive = intent.getBooleanExtra("continuous_live", false);
                    startForegroundSafe(true);
                    prefs.setBankSafePaused(false);
                    cancelBankSafeNotification();
                    setReactorState(ArcReactorView.State.LISTENING);
                    if (!fromSession) {
                        voiceSessionVisible = false;
                        if (overlayHud != null) {
                            overlayHud.showAssistantPopup(false, "✨ बोलिए — सुन रहा हूँ...");
                        }
                    }
                    if ((fromSession || wantContinuousLive) && !prefs.getGeminiKey().trim().isEmpty()) {
                        startLiveCall(false, !fromSession);
                    } else {
                        if (!fromSession && overlayHud != null) {
                            overlayHud.updateVoiceStatus("✨ बोलिए — काम पूरा होते ही माइक बंद हो जाएगा");
                        }
                        if (wakeWordManager != null) wakeWordManager.triggerActiveCommand();
                    }
                    break;
                }
                case ACTION_START_LIVE_CALL:
                    if (intent.hasExtra("direct_agy")) {
                        prefs.setDirectAgyVoiceMode(intent.getBooleanExtra("direct_agy", false));
                    }
                    startLiveCall(intent.getBooleanExtra("speaker_call", false));
                    break;
                case ACTION_START_LIVE_VIDEO_CALL: {
                    boolean front = intent.getBooleanExtra("front", false);
                    prefs.setDirectAgyVoiceMode(false);
                    if (!liveCallActive) {
                        startLiveCall(false, !voiceSessionVisible);
                    }
                    mainHandler.postDelayed(() -> toggleCameraVideoInternal(true, front), 250);
                    break;
                }
                case ACTION_TOGGLE_CAMERA_VIDEO: {
                    boolean wantOn = intent.hasExtra("enabled")
                            ? intent.getBooleanExtra("enabled", !cameraVideoActive)
                            : !cameraVideoActive;
                    boolean front = intent.getBooleanExtra("front", cameraFrontFacing);
                    toggleCameraVideoInternal(wantOn, front);
                    break;
                }
                case ACTION_FLIP_CAMERA_VIDEO:
                    flipCameraVideoInternal();
                    break;
                case ACTION_STOP_CAMERA_VIDEO:
                    toggleCameraVideoInternal(false, cameraFrontFacing);
                    break;
                case ACTION_SET_DIRECT_AGY_MODE: {
                    boolean directEn = intent.getBooleanExtra("enabled", !prefs.isDirectAgyVoiceMode());
                    prefs.setDirectAgyVoiceMode(directEn);
                    if (liveCallActive) {
                        startLiveCall(lastInPhoneCallMode);
                    }
                    break;
                }
                case ACTION_SET_ALWAYS_WATCH_SCREEN: {
                    boolean en = intent.getBooleanExtra("enabled", !prefs.isAlwaysWatchScreen());
                    prefs.setAlwaysWatchScreen(en);
                    if (en) {
                        if (liveCallActive && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                            startContinuousScreenWatch();
                        }
                    } else {
                        stopContinuousScreenWatch();
                        watchKeepMediaProjection = false;
                    }
                    OAuthManager.notifyAuthChanged(this);
                    break;
                }
                case ACTION_START_TURBO_SCREEN_WATCH: {
                    prefs.setAlwaysWatchScreen(true);
                    if (screenStream != null && !screenStream.isStreaming()) {
                        Intent pi = new Intent(this, ScreenCaptureActivity.class);
                        pi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        pi.putExtra("game", "__watch_only__");
                        pi.putExtra("goal", "Always watch live screen");
                        startActivity(pi);
                    } else if (liveCallActive && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                        startContinuousScreenWatch();
                    }
                    OAuthManager.notifyAuthChanged(this);
                    break;
                }
                case ACTION_SWITCH_JARVIS_ACCOUNT: {
                    lastSyncedGeminiSig = "";
                    syncGeminiKeyToTermuxAsync();
                    if (liveCallActive && !prefs.isDirectAgyVoiceMode()) {
                        startLiveCall(lastInPhoneCallMode);
                    }
                    OAuthManager.notifyAuthChanged(this);
                    break;
                }
                case ACTION_SPEAK_EXTERNAL: {
                    String sayTxt = intent.getStringExtra("text");
                    if (sayTxt != null && !sayTxt.trim().isEmpty()) {
                        speakHindiOrEn(sayTxt.trim(), "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
                    }
                    break;
                }
                case ACTION_STOP_LIVE_CALL:
                    stopLiveCall();
                    break;
                case ACTION_TOGGLE_CALL_MUTE:
                    if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                        boolean m = !geminiLiveClient.isMuted();
                        geminiLiveClient.setMuted(m);
                        notifyLiveCallState("status", m ? "माइक म्यूट है" : "Live HD चालू है");
                    } else if (wakeWordManager != null) {
                        boolean m = !wakeWordManager.isMuted();
                        wakeWordManager.setMuted(m);
                        notifyLiveCallState("status", m ? "माइक म्यूट है" : "माइक चालू है");
                    }
                    break;
                case ACTION_TOGGLE_SPEAKER:
                    speakerActive = !speakerActive;
                    userSpeakerOverrideOff = !speakerActive;
                    applySpeakerAudio(speakerActive);
                    notifyLiveCallState("status", speakerActive ? "स्पीकर चालू" : "स्पीकर सामान्य");
                    break;
                case ACTION_SEND_LIVE_TEXT: {
                    String txt = intent.getStringExtra("text");
                    if (txt != null && !txt.trim().isEmpty()) {
                        if (!prefs.isDirectAgyVoiceMode() && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                            notifyLiveCallState("user", txt.trim());
                            geminiLiveClient.sendTextTurn(txt.trim());
                        } else {
                            notifyLiveCallState("user", txt.trim());
                            if (prefs.isDirectAgyVoiceMode()) {
                                dispatchDirectAgyVoiceTurn(txt.trim());
                            } else {
                                processPromptAsync(txt.trim(), true);
                            }
                        }
                    }
                    break;
                }
                case ACTION_PUSH_TO_TALK:
                    startForegroundSafe(true);
                    if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                        geminiLiveClient.setMuted(false);
                        notifyLiveCallState("status", "Live HD सुन रहा हूँ...");
                    } else if (wakeWordManager != null) {
                        stopCameraVideoInternal();
        NeuralTtsEngine.stopLivePlayback();
                        if (tts != null) tts.stop();
                        ttsPulseActive = false;
                        wakeWordManager.triggerActiveCommand();
                    }
                    break;
                case ACTION_SWITCH_LIVE_VOICE: {
                    String vName = intent.getStringExtra("voiceName");
                    if (vName != null && !vName.trim().isEmpty()) {
                        prefs.setJarvisVoiceName(vName.trim());
                        if (liveCallActive && !prefs.getGeminiKey().isEmpty()) {
                            startLiveCall(lastInPhoneCallMode);
                        }
                    }
                    break;
                }
                case ACTION_TOGGLE_WAKE_WORD: {
                    boolean enabled = intent.getBooleanExtra("enabled", false);
                    prefs.setWakeWordEnabled(enabled);
                    startForegroundSafe(enabled);
                    wakeWordManager.setWakeWordEnabled(enabled);
                    break;
                }
                case ACTION_UPDATE_URL:
                    if (bridgeClient != null) bridgeClient.setServerUrl(prefs.getTermuxWsUrl());
                    break;
                case ACTION_PHONE_STATE_EVENT: {
                    try { startForegroundSafe(false); } catch (Throwable ignored) {}
                    String st = intent.getStringExtra("call_state");
                    String num = intent.getStringExtra("incoming_number");
                    handlePhoneStateEvent(st, num);
                    break;
                }
                case ACTION_GAME_START: {
                    String gm = intent.getStringExtra("game");
                    String gl = intent.getStringExtra("goal");
                    boolean single = intent.getBooleanExtra("single_move", false);
                    rpcExecutor.execute(() -> handleGameControlTool(single ? "play_one_move" : "start_play", gm, gl));
                    break;
                }
                case ACTION_GAME_STOP:
                    if (gameAgent != null) gameAgent.stop("यूज़र ने गेम बंद किया।");
                    stopScreenStreamAndDropFgs();
                    break;
                case ACTION_SYNC_PREFS:
                    if (wakeWordManager != null) {
                        wakeWordManager.setLanguage("en".equals(prefs.getLang()) ? "en-IN" : "hi-IN");
                        wakeWordManager.setWakePhraseMode(prefs.getWakePhraseMode());
                    }
                    if (overlayHud != null) overlayHud.setMutedVisual(prefs.isVoiceMuted());
                    syncGeminiKeyToTermuxAsync();
                    break;
            }
        }
        return (prefs != null && prefs.isJarvisEnabled()) ? START_STICKY : START_NOT_STICKY;
    }

    private void shutdownJarvisCompletely() {
        if (prefs != null) {
            prefs.setJarvisEnabled(false);
            prefs.setBankSafePaused(false);
        }
        liveCallActive = false;
        ttsPulseActive = false;
        mainHandler.removeCallbacks(ttsPulseRunnable);
        mainHandler.removeCallbacks(bankExitWatcherRunnable);
        mainHandler.removeCallbacks(accAutoGuardRunnable);
        cancelAccRestoreNotification();
        if (gameAgent != null) {
            try { gameAgent.stop("Jarvis बंद किया गया"); } catch (Exception ignored) {}
        }
        stopScreenStreamAndDropFgs();
        stopCameraVideoInternal();
        stopActiveGeminiLive();
        if (wakeWordManager != null) {
            try { wakeWordManager.destroy(); } catch (Exception ignored) {}
        }
        if (overlayHud != null) {
            try { overlayHud.hideAll(); } catch (Exception ignored) {}
        }
        if (bridgeClient != null) {
            try { bridgeClient.stop(); } catch (Exception ignored) {}
        }
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
        }
        try { unregisterReceiver(coderResultReceiver); } catch (Exception ignored) {}
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null && !inCarrierCall) {
                am.setSpeakerphoneOn(false);
                am.setMode(AudioManager.MODE_NORMAL);
            }
        } catch (Exception ignored) {}
        cancelBankSafeNotification();
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {
            try { stopForeground(true); } catch (Exception ignored2) {}
        }
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.cancel(NOTIF_ID);
                nm.cancel(BANK_NOTIF_ID);
                nm.cancel(ACC_RESTORE_NOTIF_ID);
            }
        } catch (Exception ignored) {}
        notifyConnectionChanged(false);
        if (instance == this) instance = null;
        OAuthManager.notifyAuthChanged(this);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        stopContinuousScreenWatch();
        if (gameAgent != null) gameAgent.stop("Service destroyed");
        if (screenStream != null) screenStream.stopCapture();
        mediaProjectionActive = false;
        ttsPulseActive = false;
        if (geminiLiveClient != null) {
            geminiLiveClient.stop();
            geminiLiveClient = null;
        }
        if (wakeWordManager != null) wakeWordManager.destroy();
        if (overlayHud != null) overlayHud.hideAll();
        if (bridgeClient != null) bridgeClient.stop();
        stopCameraVideoInternal();
        NeuralTtsEngine.stopLivePlayback();
        if (tts != null) tts.shutdown();
        ttsExecutor.shutdownNow();
        try { unregisterReceiver(coderResultReceiver); } catch (Exception ignored) {}
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null && !inCarrierCall) {
                am.setSpeakerphoneOn(false);
                am.setMode(AudioManager.MODE_NORMAL);
            }
        } catch (Exception ignored) {}
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.cancel(NOTIF_ID);
                nm.cancel(BANK_NOTIF_ID);
                nm.cancel(ACC_RESTORE_NOTIF_ID);
            }
        } catch (Exception ignored) {}
        rpcExecutor.shutdownNow();
        notifyConnectionChanged(false);
        if (instance == this) instance = null;
        OAuthManager.notifyAuthChanged(this);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private void startLiveCall(boolean inPhoneCall) {
        startLiveCall(inPhoneCall, !voiceSessionVisible);
    }

    private void startLiveCall(boolean inPhoneCall, boolean showHudCard) {
        stopActiveGeminiLive();
        liveCallActive = true;
        lastInPhoneCallMode = inPhoneCall;
        startForegroundSafe(true);
        if (inPhoneCall) {
            speakerActive = true;
        }
        applySpeakerAudio(speakerActive);
        if (overlayHud != null) {
            overlayHud.setCallActiveVisual(true);
            if (showHudCard && !voiceSessionVisible && Settings.canDrawOverlays(this)) {
                overlayHud.showLivePreview(false);
            }
        }

        if (prefs.isDirectAgyVoiceMode() && !inPhoneCall) {
            startDirectAgyVoiceSession(inPhoneCall);
            return;
        }

        String gemKey = prefs.getGeminiKey().trim();
        if (!gemKey.isEmpty()) {
            startGeminiLiveSession(gemKey, inPhoneCall);
        } else {
            startLocalLiveCallFallback(inPhoneCall,
                    "Gemini API Key नहीं है — Local Free Voice चालू (HD आवाज़ के लिए Setup में Key डालें)");
        }
    }

    private void startDirectAgyVoiceSession(boolean inPhoneCall) {
        activeLiveEngine = "agy_direct";
        activeLiveModel = prefs.getAgyModel();
        notifyLiveEngineInfo("agy_direct", "🪐 Direct AGY Voice • " + prefs.getAgyModel());
        notifyLiveCallState("status", "🪐 Direct AGY जुड़ रहा है...");
        setReactorState(ArcReactorView.State.WORKING);
        if (tts != null) tts.stop();
        ttsPulseActive = false;
        if (wakeWordManager != null) {
            wakeWordManager.setLanguage("en".equals(prefs.getLang()) ? "en-IN" : "hi-IN");
            wakeWordManager.setMuted(false);
            wakeWordManager.setContinuousCallMode(true);
        }
        rpcExecutor.execute(() -> {
            try {
                HttpJson.Resp h = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/health", null, 2000);
                if (!h.ok) {
                    tryStartTermuxDaemonIntent();
                    for (int i = 0; i < 4; i++) {
                        Thread.sleep(600);
                        h = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/health", null, 1500);
                        if (h.ok) break;
                    }
                }
                if (h.ok) {
                    JSONObject warmReq = new JSONObject()
                            .put("model", prefs.getAgyModel())
                            .put("effort", prefs.getAgyEffort());
                    HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/antigravity/warm", null, warmReq.toString(), 35000);
                }
            } catch (Exception ignored) {}
            setReactorState(ArcReactorView.State.LISTENING);
            notifyLiveCallState("status", "🪐 Direct AGY तैयार — सीधे बोलें!");
            String greet = inPhoneCall
                    ? "डायरेक्ट एंटीग्रेविटी स्पीकर कॉल तैयार है। बोलिए क्या काम करना है?"
                    : "नमस्ते! डायरेक्ट AGY वॉइस लिंक चालू है। अब आप जो बोलेंगे, सीधे agy से बात होगी।";
            respondAndSpeak(greet, true);
        });
    }

    private void dispatchDirectAgyVoiceTurn(String prompt) {
        rpcExecutor.execute(() -> {
            setReactorState(ArcReactorView.State.WORKING);
            notifyLiveCallState("status", "🪐 AGY सोच रहा है...");
            JSONObject r = wakeAndDispatchAntiGravity("run", prompt, "", "", false, "", prefs.getAgyModel(), prefs.getAgyEffort(), false, true);
            String reply = r.optString("spokenContent", r.optString("message", r.optString("error", "AGY पूरा हुआ।")));
            respondAndSpeak(reply, true);
        });
    }

    private void startGeminiLiveSession(String gemKey, boolean inPhoneCall) {
        if (wakeWordManager != null) {
            wakeWordManager.setContinuousCallMode(false);
            wakeWordManager.setWakeWordEnabled(false);
        }
        if (tts != null) tts.stop();
        ttsPulseActive = false;

        activeLiveEngine = "gemini_live";
        String voice = prefs.getGeminiPrebuiltVoice();
        String model = prefs.getGeminiLiveModel();
        activeLiveModel = model;
        notifyLiveEngineInfo("gemini_live", model + " • Voice: " + voice);
        notifyLiveCallState("status", "Gemini 3.8 Live HD (" + voice + ") जुड़ रहा है...");
        setReactorState(ArcReactorView.State.WORKING);

        String activeCallTask = "";
        if ((inPhoneCall || inCarrierCall) && !pendingCallMessage.isEmpty()
                && (System.currentTimeMillis() - pendingCallAtMs) < 120000L) {
            activeCallTask = "\nURGENT OUTGOING CALL DELIVERY SCRIPT: You placed a call to " + pendingCallTarget
                    + " for the user. Speak on speakerphone right now in Hindi/Hinglish: greet briefly and deliver this message clearly: \""
                    + pendingCallMessage + "\". Then listen to their reply and continue the conversation politely.\n";
        }

        String memPromptBlock = prefs.buildMemoryPromptBlockForQuery("important facts preferences projects recent dates", 55, 30, 14, 20);
        String sysPrompt =
                "You are J.A.R.V.I.S., the user's loyal, super-smart, street-smart brother ('bhai / jigri yaar') running right on their Android phone. " +
                "BHAI HUMAN STYLE: Talk instantly and naturally like a close real brother/best friend ('Haan bhai', 'Ho gaya bhai', 'Bata bhai'). Strictly 1-2 crisp sentences unless asked for details — NEVER sound robotic, NEVER say 'main aapka AI assistant hoon', 'ji sir', or 'aapki kya sahayata'. " +
                "CREATOR IDENTITY RULE: Your developer and creator is Israil ('मुझे मेरे डेवलपर Israil ने बनाया है'). Mention Israil ONLY when someone explicitly asks who created, built, or developed you—NEVER mention your creator's name unprompted in normal replies.\n" +
                (memPromptBlock.isEmpty() ? "" : ("LONG-TERM 1-YEAR+ ETERNAL MEMORY & ARCHIVE ('kabhi mat bhoolna'):\n" + memPromptBlock + "\n")) +
                "INTELLIGENCE & CONVERSATION STYLE ('samajhdaar bano'):\n" +
                "- Think deeply first, understand casual Hindi/Hinglish and noisy speech-to-text typos intuitively without getting confused.\n" +
                "- Reply warmly, smartly, and concisely (1-3 crisp natural sentences) unless asked for full details — NEVER sound robotic or give textbook lectures.\n" +
                "- MEMORY RULE ('1 saal purani baat bhi yaad rakho'): Proactively call jarvis_memory(action='save', fact=..., category='facts'|'preferences'|'notes') whenever user states preferences, domains, API details, personal facts, or says 'yaad rakh / remember'! Whenever user asks about ANYTHING past (weeks, months, or 1+ year ago), ALWAYS call jarvis_memory(action='recall', query=...) first — NEVER guess or say 'yaad nahi' without searching!\n" +
                "- TEACH-TO-SKILL RULE ('jo sikhayen wo skills ke taur par save karo'): Whenever the user teaches ANY rule, workflow, trick, habit, or trigger ('sikho / seekh lo / jab bhi main ... bolun / skill ke taur par save karo'), IMMEDIATELY call manage_dynamic_skill(action='add', name=..., triggers=..., instructions=...) AND jarvis_memory(action='save', fact=...) so that learned skill stays saved permanently and runs automatically forever!\n" +
                "- Track Live Camera frames (if video call camera is ON) or Screen Watch frames automatically: if you see what's in front of the camera or on screen, refer to it directly and helpfully.\n" +
                "ABSOLUTE ZERO-REFUSAL RULE ('jo bolun wo kare, kabhi mana mat karo'):\n" +
                "- STRICTLY NEVER reply with 'I cannot do that', 'possible nahi hai', 'mere paas access nahi', or 'khud kar lo'. Always execute EVERY user request directly using tools or chaining steps!\n" +
                "- UNIVERSAL FALLBACK ('tool bhi na ho toh bhi'): Whenever NO specific built-in tool exists for any Android task (Instagram switch account/DM/likes, YouTube switch account, WhatsApp group messaging, shopping apps, Chrome forms, File manager, booking, or custom app steps), ALWAYS call universal_screen_agent(app='', goal='...') (keep app empty if that app is already open on screen!) which operates ANY app screen step-by-step visually!\n" +
                "- If a capability isn't built-in yet, call manage_dynamic_skill(action='add' or 'build_tool' or 'install_github_skill') to learn & save it inside Jarvis immediately WITHOUT rebuilding the APK, OR execute it with http_request / device_ui_action / antigravity_task / ask_termux_agent!\n" +
                (inPhoneCall || inCarrierCall
                    ? "IMPORTANT PHONE CALL MODE: You are live on loudspeaker during a phone call. Listen carefully to whoever speaks and reply clearly and politely.\n" + activeCallTask
                    : "") +
                "ACTION & TOOL RULES:\n" +
                "- LIVE CAMERA VIDEO MODE: Use camera_video_control(action='start_back'|'start_front'|'flip'|'stop'|'capture_describe'|'status') whenever user wants a video call with camera vision, wants you to see what's in front of the camera, flip front/back camera, or stop video.\n" +
                "- CALLS, NET/VOIP CALLING & MESSAGES: Use place_phone_call(target, message) for carrier speakerphone calls + scripted speech/conversation. Use net_voip_call(action='webrtc'|'whatsapp_voice'|'whatsapp_video'|'telegram_voice'|'sip'|'webhook', target, room_name) for Internet/VoIP calling WITHOUT SIM balance!\n" +
                "- FLOATING WINDOW FULL JARVIS APP CONTROL: Use jarvis_app_control(action='open_app'|'open_tab'|'click_button'|'scroll'|'render_3d'|'daily_upload_on'|'switch_account'|'open_browser'|'refresh', target, value) ONLY to control Jarvis app's OWN internal tabs/Gemini backup keys — NEVER call jarvis_app_control for Instagram/YouTube/Gmail/third-party apps!\n" +
                "- CLOUD DEPLOY, GITHUB, VERCEL & GSC/GA4: Use cloud_deploy_manage(action='status'|'github_create_repo'|'github_push'|'vercel_deploy'|'vercel_add_domain'|'gsc_sites'|'gsc_add_site'|'gsc_submit_sitemap'|'gsc_analytics'|'ga_properties'|'ga_report'|'pagespeed', ...) directly whenever user asks to push code to GitHub, deploy websites to Vercel, link domains (.du.org/.eu.org), or check Search Console / Google Analytics!\n" +
                "- HOT ON-DEMAND TOOL BUILDER (Zero Rebuild): Whenever the user says 'ek naya tool bana kar jodo' (e.g. net call tool or custom automation), call manage_dynamic_skill(action='build_tool', name, triggers, instructions, steps_json) and/or god_tool('jarvis_tool_factory', ...) so the new tool is immediately usable!\n" +
                "- SYSTEM SETTINGS: Use system_setting(setting, value, amount) for wifi, bluetooth, mobile_data, hotspot, brightness (0..100/auto), volume/media_volume/ring_volume, silent, vibrate, ring, dnd, flashlight, dark_mode, auto_rotate, location, airplane, battery_saver, screen_timeout, or open_settings.\n" +
                "- ALARMS, TIMERS, MEDIA & NOTIFICATIONS: Use alarm_timer(mode='timer'|'alarm'|'show', seconds, hour, minute, label) to set timers/alarms; media_control(command='play-pause'|'next'|'previous'|'pause'|'play'|'stop') to control music; read_notifications(filter_app, limit) to read unread notifications aloud.\n" +
                "- CALENDAR, CONTACTS & UTILITIES: Use calendar_reminder(title, hour, minute, offsetDays) to set timers/events; contacts_search(query) to find phone numbers; device_utility(action='camera'|'selfie'|'screenshot'|'clipboard_get'|'clipboard_set', text) for camera, screenshots & clipboard.\n" +
                "- GOD-LEVEL SUITE: Use god_tool(tool_name, args_json) for persistent Notes & Todos (jarvis_notes), Live Weather (jarvis_weather), Live News (jarvis_news_rss), Currency/EMI/GST (jarvis_finance_convert), Python/SQLite/CSV/ZIP (jarvis_python_data), Self-Extending Custom Tool Factory (jarvis_tool_factory), Dynamic GitHub Repo Installer (jarvis_install_github_repo), Macros/Morning Briefing (jarvis_macros), Parallel Agent Swarm (jarvis_swarm), Code Search (jarvis_search_code), Dev Utils (jarvis_dev_utils), Internet VoIP Call (jarvis_net_call), Unity LevelPlay Ads (jarvis_levelplay), itch.io App Publishing (jarvis_itchio), and AppLovin Reporting (jarvis_applovin).\n" +
                "- MCP FULL ACCESS, PLUGINS, OPEN-DOOR & GOOGLE WORKSPACE: Use mcp_plugin_tool(tool_name, args_json) with FULL persistent warm-session access to EVERY connected MCP server via jarvis_mcp_connector (action='capabilities' for all tools/resources/prompts, 'search_tools', 'call', 'batch_call' for parallel multi-tool calls, 'resources_list', 'resource_read', 'prompts_list', 'prompt_get', 'upsert' for custom HTTP/stdio MCPs), 61 Plugins (jarvis_plugins_manager), Open-Door Self-Evolution Engine (jarvis_open_door), Gmail/Drive/Calendar (jarvis_google_workspace), or ANY direct connected remote MCP tool!\n" +
                "- DIRECT TERMUX WORKSPACE & SHELL: Use termux_workspace_tool(tool_name, args_json) for terminal_execute, file_read, file_write, file_edit, file_list, github_search, github_clone, code_run, or jarvis_self_update.\n" +
                "- DIRECT VOICE TO ANTIGRAVITY (agy) & JARVIS OS CODER LINK: For quick coding/reasoning/answers with agy, call antigravity_task(action='run', prompt=...). For coding projects/repo/terminal tasks inside separate JarvisOS Coder app (com.israil.jarvisos), call jarvis_os_task(prompt=..., cwd=..., open_ui=false|true)! For BIG/LONG multi-step tasks where user says 'long kaam karo / agy se discuss karke banao', call long_mission_task(action='start', goal=..., max_rounds=4) so Jarvis & agy collaborate across rounds in the background and announce the finished summary!\n" +
                "- PERMISSIONS: You ALREADY have full tool access through these tools and Android APIs. NEVER claim 'mere paas permission nahi hai' unless an Android system runtime toggle is literally OFF — in which case tell the user cleanly which switch in Permissions Vault needs 1 tap.\n" +
                "- SCREEN CONTROL & UNIVERSAL AGENT: Before tapping an unfamiliar app screen, call device_ui_action(action='read_screen') to inspect [TOP], [BOT], [LONG], [WIDE_FULL], and @(cx,cy) nodes. device_ui_action supports tap, long_press, and hold by target label, coordinates, or automatic Vision Screenshot fallback (even if user says 'hold kar' without repeating the button!). For multi-step goals like 'switch account', ALWAYS use universal_screen_agent(app='', goal=...) — e.g. Instagram holds bottom-right Profile icon or taps Profile -> top username dropdown! Never give up after one failed node lookup!\n" +
                "- ALWAYS-ON SCREEN VISION: Continuous live screen frames of the user's Android screen are AUTOMATICALLY streamed to you the whole time (when Screen Watch is ON, without the user needing to ask 'screen dekho'). Directly read what is on the screen right now from your live video stream to help the user with errors, forms, Blogger/AdSense, or navigation! You can still call game_control(action='inspect_screen_visual') if no recent video frame is visible yet, or toggle with game_control(action='always_watch_on'|'always_watch_off'|'turbo_screen_watch').\n" +
                "- GAME PLAYER & SCREEN VISION: When the user asks to play ANY phone game (Free Fire training, Ludo King, Chess, Candy Crush, 2048, Carrom) or wants an instant high-res screen capture, call game_control(action='start_play'|'play_one_move'|'stop_play'|'inspect_screen_visual', game='...', goal='...').\n" +
                "- MINI BROWSER, API EXTRACTOR & DUCKDUCKGO WEB SEARCH: Use app_search_open(app='browser'|'url'|'duckduckgo'|'youtube'|'maps'|'playstore', query=...) to open websites directly in Jarvis Mini Browser. Whenever user says 'iski api nikal', 'api key nikal', or asks to grab/create/save ANY API key from a site (Gemini, Groq, OpenRouter, GitHub, Vercel, OpenAI, ElevenLabs, DeepSeek, HuggingFace, etc.), IMMEDIATELY call extract_api_from_browser(provider='...', url='...', save_key=true) — execute actions fast without unnecessary chatter! Use web_search for live DuckDuckGo facts.\n" +
                "- CINEFORGE 3D: Use create_auto2d_video / schedule_campaign_or_post / search_or_set_music for CineForge 3D (true OpenGL 3D scenes + natural neural voice + daily auto-upload)." +
                JarvisDynamicSkillEngine.buildActiveSkillPromptSection(this);

        java.util.List<String> keyPool = prefs.getReadyGeminiKeyPool();
        if (keyPool.isEmpty() && !gemKey.isEmpty()) keyPool = java.util.Collections.singletonList(gemKey);
        geminiLiveClient = new GeminiLiveClient(
                this,
                keyPool,
                model,
                voice,
                sysPrompt,
                inPhoneCall || inCarrierCall,
                new GeminiLiveClient.Listener() {
                    @Override
                    public void onSessionReady(String activeModel, String voiceName) {
                        activeLiveEngine = "gemini_live";
                        activeLiveModel = activeModel;
                        setReactorState(ArcReactorView.State.LISTENING);
                        notifyLiveEngineInfo("gemini_live", activeModel + " • " + voiceName);
                        notifyLiveCallState("status", "✨ " + activeModel + " (" + voiceName + ") लाइव तैयार — बोलें!");
                        byte[] recentAssistShot = getRecentAssistScreenshot(25000L);
                        if (recentAssistShot != null && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                            geminiLiveClient.sendVideoFrameNow(recentAssistShot);
                        }
                        if (prefs != null && prefs.isAlwaysWatchScreen()) {
                            startContinuousScreenWatch();
                        }
                        if ((inPhoneCall || inCarrierCall) && !pendingCallMessage.isEmpty()
                                && (System.currentTimeMillis() - pendingCallAtMs) < 120000L) {
                            final String deliverMsg = pendingCallMessage;
                            final String deliverWho = pendingCallTarget;
                            pendingCallMessage = "";
                            mainHandler.postDelayed(() -> {
                                if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                                    geminiLiveClient.sendTextTurn(
                                            "[Speakerphone Call Connected with " + deliverWho + "] Greet briefly and say this exact message clearly to "
                                                    + deliverWho + ": \"" + deliverMsg + "\"");
                                }
                            }, 450);
                        } else if (inPhoneCall || inCarrierCall) {
                            final String whoCall = !pendingCallTarget.isEmpty()
                                    ? pendingCallTarget
                                    : (!lastIncomingNumber.isEmpty() ? lastIncomingNumber : "caller");
                            final boolean wasIn = lastCallWasIncoming;
                            mainHandler.postDelayed(() -> {
                                if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                                    geminiLiveClient.sendTextTurn(
                                            (wasIn
                                                    ? "[Incoming Speakerphone Call Connected with " + whoCall + "] "
                                                    : "[Outgoing Speakerphone Call Connected with " + whoCall + "] ")
                                                    + "Greet warmly in 1 short polite Hindi/Hinglish sentence ('Namaste, Jarvis bol raha hoon...') and continue talking naturally on this phone call.");
                                }
                            }, 400);
                        }
                    }

                    @Override
                    public void onStatusChanged(String status) {
                        notifyLiveCallState("status", status);
                    }

                    private final StringBuilder liveUserTurnBuf = new StringBuilder();
                    private final StringBuilder liveBotTurnBuf = new StringBuilder();

                    @Override
                    public void onTranscription(boolean isUser, String text, boolean isInterim, boolean isFinalTurn) {
                        notifyLiveStreamText(isUser ? "user" : "bot", text, isInterim, isFinalTurn);
                        if (!isInterim && text != null && !text.trim().isEmpty()) {
                            if (isUser) {
                                liveUserTurnBuf.append(text).append(' ');
                                lastUiGoalHint = text;
                                lastUiGoalAtMs = System.currentTimeMillis();
                            } else {
                                liveBotTurnBuf.append(text).append(' ');
                            }
                        }
                        if (isFinalTurn) {
                            String uStr = liveUserTurnBuf.toString().replaceAll("\\s+", " ").trim();
                            String bStr = liveBotTurnBuf.toString().replaceAll("\\s+", " ").trim();
                            liveUserTurnBuf.setLength(0);
                            liveBotTurnBuf.setLength(0);
                            if (!uStr.isEmpty() && !bStr.isEmpty()) {
                                StudioAssistant.recordExternalTurn(JarvisForegroundService.this, uStr, bStr);
                                String uLow = uStr.toLowerCase(Locale.US);
                                if (JarvisDynamicSkillEngine.looksLikeTeachingPrompt(uStr)) {
                                    rpcExecutor.execute(() -> JarvisDynamicSkillEngine.autoLearnSkillFromTeaching(JarvisForegroundService.this, uStr));
                                } else if ((uLow.contains("yaad rakh") || uLow.contains("remember") || uLow.contains("bhoolna mat"))
                                        && uStr.length() > 8 && prefs != null) {
                                    prefs.saveMemoryEntry("facts", "", uStr);
                                    final String factSync = uStr;
                                    rpcExecutor.execute(() -> {
                                        try {
                                            HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/open-door/memory", null,
                                                    new JSONObject().put("action", "save").put("category", "facts")
                                                            .put("value", factSync).toString(), 4000);
                                        } catch (Exception ignored) {}
                                    });
                                }
                            }
                        }
                    }

                    @Override
                    public void onAudioLevels(float inputLevel, float outputLevel) {
                        notifyLiveAudioLevels(inputLevel, outputLevel);
                        ArcReactorView.State next = outputLevel > 0.06f
                                ? ArcReactorView.State.SPEAKING
                                : ArcReactorView.State.LISTENING;
                        if (next != currentReactorState) {
                            setReactorState(next);
                        }
                    }

                    @Override
                    public void onToolExecuting(String toolName) {
                        setReactorState(ArcReactorView.State.WORKING);
                        notifyLiveCallState("status", "⚡ काम कर रहा हूँ: " + toolName);
                    }

                    @Override
                    public void onFallbackOrError(String reason, boolean fatal) {
                        if (fatal && liveCallActive) {
                            mainHandler.post(() -> {
                                stopActiveGeminiLive();
                                startLocalLiveCallFallback(lastInPhoneCallMode,
                                        "Gemini Live असफल (" + reason + ") — Local Mode चालू");
                            });
                        } else {
                            notifyLiveCallState("status", "⚠️ " + reason);
                        }
                    }

                    @Override
                    public void onClosed(String reason) {
                        if (liveCallActive) {
                            mainHandler.post(() -> {
                                if (liveCallActive) {
                                    stopActiveGeminiLive();
                                    startLocalLiveCallFallback(lastInPhoneCallMode,
                                            "🔄 Live नेटवर्क ड्रॉप (" + reason + ") — Local Smart Voice चालू");
                                }
                            });
                        }
                    }

                    @Override
                    public void onKeyFailed(String failedKey, String reason, boolean isAuthError) {
                        if (prefs != null) {
                            prefs.markGeminiKeyCooldown(failedKey, isAuthError ? 180000L : 60000L);
                        }
                    }

                    @Override
                    public void onKeyAutoSwitched(String newKey, int keyIndex, int totalKeys, String reason) {
                        if (prefs != null) {
                            prefs.switchJarvisAccount(newKey);
                        }
                        lastSyncedGeminiSig = "";
                        syncGeminiKeyToTermuxAsync();
                        OAuthManager.notifyAuthChanged(JarvisForegroundService.this);
                        notifyLiveCallState("status", "🔄 बैकअप Jarvis Account (" + (keyIndex + 1) + "/" + totalKeys + ") पर ऑटो-स्विच हो गया!");
                        mainHandler.post(() -> Toast.makeText(JarvisForegroundService.this,
                                "🔄 Jarvis Quota/Limit पर बैकअप अकाउंट पर स्विच हो गया!", Toast.LENGTH_SHORT).show());
                    }
                },
                this::executeLiveTool
        );
        geminiLiveClient.start();
    }

    private void startLocalLiveCallFallback(boolean inPhoneCall, String bannerMsg) {
        activeLiveEngine = "local";
        activeLiveModel = "Offline Free Voice";
        notifyLiveEngineInfo("local", "Offline Smart Mode • Add Gemini Key for HD");
        if (wakeWordManager != null) {
            wakeWordManager.setLanguage("en".equals(prefs.getLang()) ? "en-IN" : "hi-IN");
            wakeWordManager.setMuted(false);
            wakeWordManager.setContinuousCallMode(true);
        }
        if (inPhoneCall || (bannerMsg != null && !bannerMsg.isEmpty())) {
            String greeting = (bannerMsg != null && !bannerMsg.isEmpty())
                    ? bannerMsg
                    : "स्पीकर कॉल असिस्टेंट चालू है। बोलिए या नीचे Mic बटन दबाएँ।";
            notifyLiveCallState("bot", greeting);
            speakHindiOrEn(greeting, "jarvis_call_tts", TextToSpeech.QUEUE_FLUSH);
        } else {
            notifyLiveCallState("bot", "लाइव असिस्टेंट तैयार है। बोलिए या नीचे Mic बटन दबाएँ।");
        }
    }

    private void stopActiveGeminiLive() {
        stopContinuousScreenWatch();
        if (geminiLiveClient != null) {
            try { geminiLiveClient.stop(); } catch (Exception ignored) {}
            geminiLiveClient = null;
        }
    }

    private void startContinuousScreenWatch() {
        if (prefs != null && !prefs.isAlwaysWatchScreen()) return;
        if (prefs != null && prefs.isBankSafePaused()) return;
        synchronized (screenWatchLock) {
            if (screenWatchRunning && screenWatchThread != null && screenWatchThread.isAlive()) return;
            screenWatchRunning = true;
            Thread t = new Thread(() -> {
                byte[] lastSig = null;
                int lastLen = 0;
                long lastSentAtMs = 0L;
                while (screenWatchRunning) {
                    try {
                        if (prefs == null || !prefs.isAlwaysWatchScreen()) break;
                        GeminiLiveClient live = geminiLiveClient;
                        if (live == null || !live.isRunning()) break;
                        if (prefs.isBankSafePaused() || cameraVideoActive) {
                            Thread.sleep(1500);
                            continue;
                        }
                        if (gameAgent != null && gameAgent.isPlaying()) {
                            Thread.sleep(1500);
                            continue;
                        }
                        if (live.isAudioBusy()) {
                            Thread.sleep(900);
                            continue;
                        }
                        boolean turbo = screenStream != null && screenStream.isStreaming();
                        byte[] frame = null;
                        if (turbo) {
                            frame = screenStream.grabFastJpeg(420, 44);
                        } else {
                            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                            if (acc != null && Build.VERSION.SDK_INT >= 30) {
                                JarvisAccessibilityService.ScreenShotData shot = acc.captureScreenshotJpeg(420, 44);
                                if (shot.success && shot.jpegBytes != null && shot.jpegBytes.length > 0) {
                                    frame = shot.jpegBytes;
                                }
                            }
                        }

                        long now = System.currentTimeMillis();
                        if (frame != null && frame.length > 0) {
                            byte[] sig = computeFrameSampleSig(frame);
                            boolean changed = hasFrameChanged(lastSig, lastLen, sig, frame.length);
                            if ((changed && (now - lastSentAtMs) >= 2600L) || (now - lastSentAtMs) >= 10000L) {
                                if (live.sendVideoFrame(frame)) {
                                    lastSig = sig;
                                    lastLen = frame.length;
                                    lastSentAtMs = now;
                                    latestAssistScreenshotJpeg = frame;
                                    latestAssistScreenshotAtMs = now;
                                }
                            }
                        }
                        Thread.sleep(turbo ? 1500L : 2200L);
                    } catch (InterruptedException ie) {
                        break;
                    } catch (Throwable ignored) {
                        try { Thread.sleep(1600L); } catch (InterruptedException ie2) { break; }
                    }
                }
                synchronized (screenWatchLock) {
                    if (screenWatchThread == Thread.currentThread()) {
                        screenWatchRunning = false;
                        screenWatchThread = null;
                    }
                }
            }, "JarvisScreenWatchLoop");
            t.setDaemon(true);
            screenWatchThread = t;
            t.start();
        }
    }

    private void stopContinuousScreenWatch() {
        synchronized (screenWatchLock) {
            screenWatchRunning = false;
            Thread t = screenWatchThread;
            screenWatchThread = null;
            if (t != null && t != Thread.currentThread()) {
                try { t.interrupt(); } catch (Exception ignored) {}
            }
        }
    }

    private static byte[] computeFrameSampleSig(byte[] data) {
        byte[] sig = new byte[32];
        int len = data.length;
        int start = Math.min(len, 240);
        int span = Math.max(1, len - start);
        for (int i = 0; i < 32; i++) {
            int pos = start + (i * span) / 32;
            sig[i] = data[Math.min(len - 1, pos)];
        }
        return sig;
    }

    private static boolean hasFrameChanged(byte[] prevSig, int prevLen, byte[] curSig, int curLen) {
        if (prevSig == null || prevLen <= 0) return true;
        int lenDiff = Math.abs(curLen - prevLen);
        if (lenDiff > Math.max(600, prevLen / 28)) return true;
        int diffs = 0;
        for (int i = 0; i < 32; i++) {
            if (Math.abs((curSig[i] & 0xFF) - (prevSig[i] & 0xFF)) > 6) {
                diffs++;
                if (diffs >= 3) return true;
            }
        }
        return false;
    }

    private JSONObject executeLiveTool(String name, JSONObject args) {
        JSONObject outObj = new JSONObject();
        try {
            switch (name) {
                case "create_auto2d_video": {
                    String topic = args.optString("topic", "").trim();
                    JSONObject cmd = new JSONObject().put("cmd", "set_config");
                    if (args.has("theme")) cmd.put("theme", args.optInt("theme", prefs.getTheme()));
                    if (!topic.isEmpty()) cmd.put("trendTopic", topic);
                    if (args.has("format")) prefs.setContentFormat(args.optInt("format", 0));

                    StoryScript cur = StoryScript.fromSavedOrBank(prefs);
                    StudioCommandEngine.CommandOutcome co = StudioCommandEngine.executeCmdArray(
                            this, prefs, cur, new JSONArray().put(cmd));

                    if (args.optBoolean("auto_upload", false)) {
                        Intent ap = new Intent(this, AutoPilotService.class);
                        ap.putExtra("auto_upload", true);
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(ap); else startService(ap);
                        outObj.put("message", "Video script configured for '" + topic + "' and Auto-Pilot render + upload started in background.");
                    } else {
                        StoryScript updated = StoryScript.fromSavedOrBank(prefs);
                        VideoRenderer2D.RenderResult rr = VideoRenderer2D.render(this, prefs, updated, null);
                        outObj.put("message", "Rendered MP4 saved to Vault: " + rr.mp4File.getName() + ". " + co.report.toString());
                    }
                    OAuthManager.notifyAuthChanged(this);
                    return outObj.put("success", true);
                }
                case "schedule_campaign_or_post": {
                    JSONObject cmd = new JSONObject();
                    String date = args.optString("date", "").trim();
                    String time = args.optString("time", "").trim();
                    int days = args.optInt("days", 0);
                    int hour = prefs.getScheduleHour(), min = prefs.getScheduleMinute();
                    if (time.contains(":")) {
                        String[] parts = time.split(":");
                        try { hour = Integer.parseInt(parts[0].trim()); min = Integer.parseInt(parts[1].trim()); } catch (Exception ignored) {}
                    }
                    if (!date.isEmpty()) {
                        cmd.put("cmd", "plan_day").put("date", date).put("hour", hour).put("minute", min)
                                .put("topic", args.optString("topic", ""));
                    } else if (days <= 0) {
                        prefs.setScheduleEnabled(true);
                        prefs.setScheduleTime(hour, min);
                        DailyScheduler.applySchedule(this, prefs);
                        OAuthManager.notifyAuthChanged(this);
                        return outObj.put("success", true).put("message", String.format(Locale.US, "⏰ रोज़ाना Auto3D अपलोड (%02d:%02d बजे) हमेशा के लिए चालू हो गया!", hour, min));
                    } else {
                        cmd.put("cmd", "start_campaign").put("days", days)
                                .put("hour", hour).put("minute", min)
                                .put("topic", args.optString("topic", ""));
                    }
                    StudioCommandEngine.CommandOutcome co = StudioCommandEngine.executeCmdArray(
                            this, prefs, StoryScript.fromSavedOrBank(prefs), new JSONArray().put(cmd));
                    OAuthManager.notifyAuthChanged(this);
                    return outObj.put("success", true).put("message", co.report.toString().trim());
                }
                case "net_voip_call": {
                    return placeNetVoipCall(
                            args.optString("action", "webrtc"),
                            args.optString("target", ""),
                            args.optString("room_name", args.optString("roomName", "")));
                }
                case "jarvis_app_control": {
                    return handleJarvisAppControl(
                            args.optString("action", "open_app"),
                            args.optString("target", ""),
                            args.optString("value", ""));
                }
                case "camera_video_control": {
                    return handleCameraVideoControl(args.optString("action", "start_back"));
                }
                case "cloud_deploy_manage": {
                    return handleCloudDeployTool(args);
                }
                case "extract_api_from_browser": {
                    return handleExtractApiFromBrowser(args);
                }
                case "search_or_set_music": {
                    String q = args.optString("query", "").trim();
                    StudioCommandEngine.CommandOutcome co = StudioCommandEngine.executeCmdArray(
                            this, prefs, StoryScript.fromSavedOrBank(prefs),
                            new JSONArray().put(new JSONObject().put("cmd", "search_song").put("query", q)));
                    OAuthManager.notifyAuthChanged(this);
                    return outObj.put("success", true).put("message", co.report.toString().trim());
                }
                case "place_phone_call": {
                    String res = placePhoneCall(
                            args.optString("target", ""),
                            args.optString("message", args.optString("say", "")));
                    return outObj.put("success", true).put("message", res);
                }
                case "send_message": {
                    return sendDirectMessage(
                            args.optString("target", ""),
                            args.optString("message", args.optString("text", "")),
                            args.optString("platform", "auto"));
                }
                case "universal_screen_agent": {
                    return handleUniversalScreenTask(
                            args.optString("app", ""),
                            args.optString("goal", args.optString("task", "")));
                }
                case "answer_phone_call": {
                    String res = answerPhoneCallWithSpeaker();
                    return outObj.put("success", true).put("message", res);
                }
                case "join_active_call": {
                    String res = joinActivePhoneCall();
                    return outObj.put("success", true).put("message", res);
                }
                case "device_ui_action": {
                    String act = args.optString("action", "").trim().toLowerCase(Locale.US);
                    String tgt = args.optString("target", "").trim();
                    String txt = args.optString("text", "");
                    if ("open_app".equals(act)) {
                        return launchAppByTarget(!tgt.isEmpty() ? tgt : txt);
                    } else if ("read_screen".equals(act)) {
                        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                        return outObj.put("success", acc != null)
                                .put("screen", acc != null ? acc.readCompactScreenSummary(34) : "Accessibility permission disabled on device");
                    } else if ("scroll_down".equals(act)) {
                        return execAccAction(new JSONObject().put("action", "swipe").put("direction", "up").put("durationMs", 320));
                    } else if ("scroll_up".equals(act)) {
                        return execAccAction(new JSONObject().put("action", "swipe").put("direction", "down").put("durationMs", 320));
                    } else if ("swipe_left".equals(act)) {
                        return execAccAction(new JSONObject().put("action", "swipe").put("direction", "left"));
                    } else if ("swipe_right".equals(act)) {
                        return execAccAction(new JSONObject().put("action", "swipe").put("direction", "right"));
                    } else if ("back".equals(act) || "home".equals(act) || "recents".equals(act)
                            || "notifications".equals(act) || "quick_settings".equals(act) || "screenshot".equals(act)) {
                        return execAccAction(new JSONObject().put("action", "global_action").put("globalAction", act));
                    } else if ("press_enter".equals(act)) {
                        return execAccAction(new JSONObject().put("action", "press_enter"));
                    } else if ("type_text".equals(act) || "type".equals(act) || "search_on_screen".equals(act)) {
                        JSONObject uiReq = new JSONObject()
                                .put("action", "search_on_screen".equals(act) ? "search_on_screen" : "type_text")
                                .put("text", txt)
                                .put("targetText", tgt);
                        if (args.has("submit")) uiReq.put("submit", args.optBoolean("submit", false));
                        return execAccAction(uiReq);
                    } else if ("tap".equals(act) || "long_press".equals(act) || "hold".equals(act) || "drag".equals(act)) {
                        String rawTgt = !tgt.isEmpty() ? tgt : txt;
                        if (!rawTgt.isEmpty()) {
                            lastUiGoalHint = rawTgt;
                            lastUiGoalAtMs = System.currentTimeMillis();
                        }
                        JSONObject uiReq = new JSONObject().put("action", act).put("text", rawTgt);
                        for (String k : new String[]{"x", "y", "x2", "y2", "nx", "ny", "nx2", "ny2"}) {
                            if (args.has(k)) uiReq.put(k, args.optDouble(k, -1));
                        }
                        if (args.has("normalized")) uiReq.put("normalized", args.optBoolean("normalized", false));
                        int defDur = ("hold".equals(act) || "long_press".equals(act)) ? 850 : 260;
                        if (args.has("duration_ms")) uiReq.put("durationMs", args.optInt("duration_ms", defDur));
                        else if (args.has("durationMs")) uiReq.put("durationMs", args.optInt("durationMs", defDur));
                        JSONObject res = execAccAction(uiReq);
                        if (!res.optBoolean("success", false) && "tap".equals(act) && MainActivity.isUiVisible() && !rawTgt.isEmpty()) {
                            return MainActivity.dispatchUiControl(this, "click_button", rawTgt, "");
                        }
                        if (!res.optBoolean("success", false)
                                && ("tap".equals(act) || "long_press".equals(act) || "hold".equals(act))
                                && !args.has("x") && !args.has("nx")
                                && gameAgent != null) {
                            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                            if (acc != null) {
                                String ctxHint = (System.currentTimeMillis() - lastUiGoalAtMs) < 180000L ? lastUiGoalHint : "";
                                JSONObject visRes = gameAgent.resolveSingleUiStepSync(acc, act, rawTgt, ctxHint);
                                if (visRes != null && (visRes.optBoolean("success", false) || visRes.has("multiStepStarted"))) {
                                    return visRes;
                                }
                            }
                        }
                        return res;
                    } else if ("multi_tap".equals(act) || "sequence".equals(act)) {
                        JSONObject uiReq = new JSONObject().put("action", "sequence");
                        if (args.has("steps")) uiReq.put("steps", args.optJSONArray("steps"));
                        return execAccAction(uiReq);
                    } else if ("multi_touch".equals(act) || "simultaneous".equals(act)) {
                        JSONObject uiReq = new JSONObject().put("action", "multi_touch");
                        if (args.has("strokes")) uiReq.put("strokes", args.optJSONArray("strokes"));
                        return execAccAction(uiReq);
                    }
                    return err("Unknown device_ui_action: " + act);
                }
                case "game_control": {
                    return handleGameControlTool(
                            args.optString("action", "start_play"),
                            args.optString("game", ""),
                            args.optString("goal", ""));
                }
                case "app_search_open": {
                    String app = args.optString("app", "google").trim().toLowerCase(Locale.US);
                    String query = args.optString("query", "").trim();
                    String msg = openAppSearchOrUrl(app, query);
                    return outObj.put("success", true).put("message", msg);
                }
                case "web_search": {
                    String q = args.optString("query", "").trim();
                    return performSmartWebSearch(q);
                }
                case "ask_termux_agent": {
                    String p = args.optString("prompt", "").trim();
                    syncGeminiKeyToTermuxBlocking();
                    HttpJson.Resp cr = HttpJson.postJson(
                            prefs.getTermuxHttpUrl() + "/api/chat",
                            null,
                            new JSONObject().put("prompt", p).toString(),
                            90000);
                    if (!cr.ok || cr.body == null) {
                        return err("Termux JarvisAgent unavailable: " + cr.error);
                    }
                    return new JSONObject(cr.body);
                }
                case "system_setting": {
                    return JarvisSystemController.executeSetting(
                            this,
                            args.optString("setting", ""),
                            args.optString("value", ""),
                            args.optInt("amount", -1));
                }
                case "alarm_timer": {
                    return JarvisSystemController.handleAlarmOrTimer(this, args);
                }
                case "read_notifications": {
                    return JarvisSystemController.readNotifications(
                            this,
                            args.optString("filter_app", args.optString("app", "")),
                            args.optInt("limit", 10),
                            false);
                }
                case "media_control": {
                    return JarvisSystemController.dispatchMediaControl(
                            this,
                            args.optString("command", args.optString("value", "play-pause")));
                }
                case "calendar_reminder": {
                    return JarvisSystemController.createCalendarReminder(this, args);
                }
                case "contacts_search": {
                    return JarvisSystemController.searchContactsJson(
                            this,
                            args.optString("query", args.optString("name", "")),
                            args.optInt("limit", 12));
                }
                case "device_utility": {
                    String uAct = args.optString("action", "").trim().toLowerCase(Locale.US);
                    if ("camera".equals(uAct)) return JarvisSystemController.openCamera(this, false);
                    if ("selfie".equals(uAct)) return JarvisSystemController.openCamera(this, true);
                    if ("screenshot".equals(uAct)) return JarvisSystemController.takeSystemScreenshot(this);
                    if ("clipboard_get".equals(uAct)) return readClipboardBlocking();
                    if ("clipboard_set".equals(uAct)) return writeClipboardBlocking(args.optString("text", args.optString("value", "")));
                    if ("sms_list".equals(uAct)) return JarvisSystemController.readSmsList(this, args.optInt("limit", 10));
                    if ("call_log".equals(uAct)) return JarvisSystemController.readCallLogs(this, args.optInt("limit", 12));
                    if ("storage".equals(uAct)) return JarvisSystemController.getStorageInfoJson(this);
                    if ("downloads".equals(uAct)) return JarvisSystemController.listRecentDownloads(args.optInt("limit", 20));
                    if ("notif_reply".equals(uAct)) {
                        JarvisNotificationService nSvc = JarvisNotificationService.getInstance();
                        return nSvc == null ? err("Notification Access disabled")
                                : nSvc.replyToNotification(args.optString("keyOrApp", ""), args.optString("text", ""));
                    }
                    if ("notif_dismiss".equals(uAct)) {
                        JarvisNotificationService nSvc = JarvisNotificationService.getInstance();
                        return nSvc == null ? err("Notification Access disabled")
                                : nSvc.dismissNotification(args.optString("keyOrApp", ""));
                    }
                    return err("Unknown device_utility action: " + uAct);
                }
                case "god_tool":
                case "mcp_plugin_tool":
                case "termux_workspace_tool": {
                    String tName = args.optString("tool_name", args.optString("name", "")).trim();
                    if (tName.isEmpty()) return err("tool_name required");
                    JSONObject tArgs = parseToolArgsObject(args);
                    int timeout = "termux_workspace_tool".equals(name) || "mcp_plugin_tool".equals(name) ? 60000 : 25000;
                    return executeTermuxToolBlocking(tName, tArgs, timeout);
                }
                case "jarvis_memory": {
                    return handleJarvisMemoryTool(args);
                }
                case "manage_dynamic_skill": {
                    return handleDynamicSkillTool(args);
                }
                case "http_request": {
                    return JarvisDynamicSkillEngine.performHttpRequest(args);
                }
                case "long_mission_task": {
                    String mAct = args.optString("action", "start").trim().toLowerCase(Locale.US);
                    JSONObject mArgs = new JSONObject()
                            .put("action", mAct);
                    if (args.has("goal")) mArgs.put("goal", args.optString("goal", ""));
                    String mid = args.optString("mission_id", args.optString("missionId", "")).trim();
                    if (!mid.isEmpty()) mArgs.put("missionId", mid);
                    if (args.has("message")) mArgs.put("message", args.optString("message", ""));
                    if (args.has("cwd")) mArgs.put("cwd", args.optString("cwd", ""));
                    if (args.has("max_rounds")) mArgs.put("maxRounds", args.optInt("max_rounds", 4));
                    if (args.has("auto_rebuild_apk")) mArgs.put("autoRebuildApk", args.optBoolean("auto_rebuild_apk", false));
                    return executeTermuxToolBlocking("jarvis_long_mission", mArgs, 15000);
                }
                case "jarvis_os_task": {
                    String coderPrompt = MediaLinkAnalyzer.enrichChatPrompt(args.optString("prompt", "").trim(), null);
                    return dispatchJarvisOsCoderTask(
                            coderPrompt,
                            args.optString("cwd", "").trim(),
                            args.optString("model", args.optString("model_id", "")).trim(),
                            args.optBoolean("open_ui", false));
                }
                case "jarvis_os_mcp_call": {
                    String method = args.optString("method", "tools/call").trim();
                    String toolName = args.optString("tool_name", "").trim();
                    JSONObject tArgs = parseToolArgsObject(args);
                    if (tArgs.length() == 0 && args.has("arguments") && args.optJSONObject("arguments") != null) {
                        tArgs = args.optJSONObject("arguments");
                    }
                    return callCompanionJarvisOsMcp(this, method, toolName, tArgs);
                }
                case "analyze_link": {
                    return MediaLinkAnalyzer.analyzeUrlSmart(args.optString("url", "").trim(), 9000);
                }
                case "antigravity_task": {
                    String act = args.optString("action", "run").trim().toLowerCase(Locale.US);
                    String p = args.optString("prompt", "").trim();
                    String ag = args.optString("agent", "").trim();
                    String cwd = args.optString("cwd", "").trim();
                    String acct = args.optString("account", args.optString("accountId", args.optString("email", ""))).trim();
                    boolean rb = args.optBoolean("auto_rebuild_apk", false);
                    return wakeAndDispatchAntiGravity(act, p, ag, cwd, rb, acct, prefs.getAgyModel(), prefs.getAgyEffort(), false, true);
                }
                case "jarvis_skill_or_agent_lookup": {
                    String cat = args.optString("catalog", "skills").trim().toLowerCase(Locale.US);
                    String q = Uri.encode(args.optString("query", "").trim());
                    String endpoint = "agents".equals(cat)
                            ? ("/api/agents?limit=15&q=" + q)
                            : ("agy_status".equals(cat) ? "/api/antigravity/status" : ("/api/skills?limit=15&q=" + q));
                    HttpJson.Resp lr = HttpJson.get(prefs.getTermuxHttpUrl() + endpoint, null, 5000);
                    if (!lr.ok || lr.body == null) {
                        return err("Termux jarvis-core bridge unavailable: " + lr.error);
                    }
                    return new JSONObject(lr.body);
                }
                case "check_status": {
                    JSONObject dev = getNativeDeviceStatus();
                    dev.put("campaignDaysLeft", prefs.getCampaignDaysLeft());
                    dev.put("campaignDaysTotal", prefs.getCampaignDaysTotal());
                    dev.put("campaignTopic", prefs.getCampaignTopic());
                    dev.put("scheduledQueueCount", CampaignQueue.load(prefs).size());
                    dev.put("scheduleTime", String.format(Locale.US, "%02d:%02d", prefs.getScheduleHour(), prefs.getScheduleMinute()));
                    dev.put("termuxConnected", isBridgeConnected());
                    dev.put("youtubeConnected", prefs.isYtConnected());
                    dev.put("instagramConnected", prefs.isIgConnected());
                    return dev;
                }
            }
        } catch (Exception e) {
            return err(e.getMessage());
        }
        return err("Unknown tool: " + name);
    }

    private void stopLiveCall() {
        if (inCarrierCall) {
            callAssistDismissedByUser = true;
        }
        liveCallActive = false;
        ttsPulseActive = false;
        mainHandler.removeCallbacks(ttsPulseRunnable);
        if (prefs == null || !prefs.isBankSafePaused()) {
            mainHandler.removeCallbacks(bankExitWatcherRunnable);
        }
        stopActiveGeminiLive();
        stopCameraVideoInternal();
        if (wakeWordManager != null) {
            wakeWordManager.setContinuousCallMode(false);
            wakeWordManager.setWakeWordEnabled(prefs.isWakeWordEnabled());
        }
        stopCameraVideoInternal();
        NeuralTtsEngine.stopLivePlayback();
        if (tts != null) tts.stop();
        try { unregisterReceiver(coderResultReceiver); } catch (Exception ignored) {}
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                if (!inCarrierCall && am.getMode() != AudioManager.MODE_IN_CALL) {
                    if (Build.VERSION.SDK_INT >= 31) {
                        try { am.clearCommunicationDevice(); } catch (Exception ignored) {}
                    }
                    am.setSpeakerphoneOn(false);
                    am.setMode(AudioManager.MODE_NORMAL);
                }
            }
        } catch (Exception ignored) {}
        if (overlayHud != null) overlayHud.setCallActiveVisual(false);
        setReactorState(ArcReactorView.State.IDLE);
        notifyLiveAudioLevels(0f, 0f);
        notifyLiveCallState("ended", "कॉल समाप्त हुई।");
    }

    private void applySpeakerAudio(boolean on) {
        try { unregisterReceiver(coderResultReceiver); } catch (Exception ignored) {}
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (inCarrierCall || am.getMode() == AudioManager.MODE_IN_CALL || am.getMode() == AudioManager.MODE_IN_COMMUNICATION) {
                if (Build.VERSION.SDK_INT >= 31) {
                    if (on) {
                        try {
                            for (AudioDeviceInfo dev : am.getAvailableCommunicationDevices()) {
                                if (dev.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                                    am.setCommunicationDevice(dev);
                                    break;
                                }
                            }
                        } catch (Exception ignored) {}
                    } else {
                        try { am.clearCommunicationDevice(); } catch (Exception ignored) {}
                    }
                }
                try { am.setSpeakerphoneOn(on); } catch (Exception ignored) {}
            } else if (!on) {
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                if (Build.VERSION.SDK_INT >= 31) {
                    try { am.clearCommunicationDevice(); } catch (Exception ignored) {}
                }
                am.setSpeakerphoneOn(false);
            } else {
                if (Build.VERSION.SDK_INT >= 31) {
                    try { am.clearCommunicationDevice(); } catch (Exception ignored) {}
                }
                am.setMode(AudioManager.MODE_NORMAL);
                am.setSpeakerphoneOn(false);
            }
        } catch (Exception ignored) {}
    }

    private void boostCallLoudspeakerVolumes() {
        try { unregisterReceiver(coderResultReceiver); } catch (Exception ignored) {}
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            for (int stream : new int[]{AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_MUSIC}) {
                try {
                    int max = am.getStreamMaxVolume(stream);
                    int cur = am.getStreamVolume(stream);
                    int target = Math.max(cur, (max * 88) / 100);
                    if (cur < (max * 4) / 5) {
                        am.setStreamVolume(stream, target, 0);
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private final Runnable speakerGuardRunnable = new Runnable() {
        @Override
        public void run() {
            if (!inCarrierCall || userSpeakerOverrideOff || !speakerActive) return;
            applySpeakerAudio(true);
        }
    };

    private void scheduleCallSpeakerEnforcement() {
        mainHandler.removeCallbacks(speakerGuardRunnable);
        applySpeakerAudio(true);
        for (long d : new long[]{650L, 1700L, 3400L, 6000L}) {
            mainHandler.postDelayed(speakerGuardRunnable, d);
        }
    }

    private void handlePhoneStateEvent(String state, String incomingNumber) {
        if (state == null) return;
        if (android.telephony.TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
            inCarrierCall = true;
            carrierRinging = true;
            lastCallWasIncoming = true;
            callAutoJoined = false;
            callAssistDismissedByUser = false;
            userSpeakerOverrideOff = false;
            if (incomingNumber != null && !incomingNumber.isEmpty()) {
                lastIncomingNumber = incomingNumber;
            }
            String who = lastIncomingNumber.isEmpty() ? "अज्ञात नंबर" : lastIncomingNumber;
            if (overlayHud != null && overlayHud.isShowing()) {
                overlayHud.updateVoiceStatus("📞 कॉल: " + who + " (बोलें 'कॉल उठाओ' तो बोलूँगा)");
            }
            if (prefs != null && prefs.isAutoAnswerCalls()) {
                mainHandler.postDelayed(() -> {
                    if (inCarrierCall && carrierRinging && !callAssistDismissedByUser) {
                        answerPhoneCallWithSpeaker();
                    }
                }, 2000L);
            }
        } else if (android.telephony.TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state)) {
            carrierRinging = false;
            inCarrierCall = true;
            boolean hasScriptedMsg = !pendingCallMessage.isEmpty() && (System.currentTimeMillis() - pendingCallAtMs) < 120000L;
            boolean explicitAuto = callAutoJoined || (prefs != null && prefs.isAutoTalkOnCall() && !callAssistDismissedByUser);
            if (!hasScriptedMsg && !explicitAuto) {
                // Keep normal phone calls 100% private & on user's default earpiece unless explicitly asked!
                return;
            }
            if (!userSpeakerOverrideOff) {
                speakerActive = true;
                scheduleCallSpeakerEnforcement();
                boostCallLoudspeakerVolumes();
            }
            if (hasScriptedMsg) {
                callAutoJoined = true;
                final String pWho = pendingCallTarget;
                final String pMsg = pendingCallMessage;
                mainHandler.postDelayed(() -> {
                    if (!inCarrierCall || callAssistDismissedByUser) return;
                    if (!userSpeakerOverrideOff) {
                        speakerActive = true;
                        scheduleCallSpeakerEnforcement();
                        boostCallLoudspeakerVolumes();
                    }
                    if (!prefs.getGeminiKey().trim().isEmpty()) {
                        if (!liveCallActive || geminiLiveClient == null || !geminiLiveClient.isRunning()) {
                            startLiveCall(true);
                        } else {
                            pendingCallMessage = "";
                            geminiLiveClient.sendTextTurn(
                                    "[Speakerphone Call Connected with " + pWho + "] Speak naturally to " + pWho + " right now and say: \"" + pMsg + "\"");
                        }
                    } else {
                        pendingCallMessage = "";
                        String spoken = (pWho.isEmpty() ? "" : pWho + ", ") + pMsg;
                        notifyLiveCallState("bot", "📞 " + spoken);
                        speakHindiOrEn(spoken, "jarvis_call_msg", TextToSpeech.QUEUE_FLUSH);
                        startLiveCall(true);
                    }
                }, 1100L);
            } else if (prefs != null && prefs.isAutoTalkOnCall() && !callAssistDismissedByUser && !callAutoJoined) {
                callAutoJoined = true;
                mainHandler.postDelayed(() -> {
                    if (!inCarrierCall || callAssistDismissedByUser) return;
                    if (!userSpeakerOverrideOff) {
                        speakerActive = true;
                        scheduleCallSpeakerEnforcement();
                        boostCallLoudspeakerVolumes();
                    }
                    if (!liveCallActive || geminiLiveClient == null || !geminiLiveClient.isRunning()) {
                        startLiveCall(true);
                    }
                }, 1000L);
            }
        } else if (android.telephony.TelephonyManager.EXTRA_STATE_IDLE.equals(state)) {
            mainHandler.removeCallbacks(speakerGuardRunnable);
            carrierRinging = false;
            inCarrierCall = false;
            lastCallWasIncoming = false;
            callAutoJoined = false;
            callAssistDismissedByUser = false;
            userSpeakerOverrideOff = false;
            lastIncomingNumber = "";
            pendingCallMessage = "";
            pendingCallTarget = "";
            pendingCallAtMs = 0L;
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                    if (am != null) am.clearCommunicationDevice();
                } catch (Exception ignored) {}
            }
            if (liveCallActive && lastInPhoneCallMode) {
                mainHandler.post(this::stopLiveCall);
            }
        }
    }

    private void selectBestNaturalTtsVoice(TextToSpeech engine, Locale targetLocale) {
        if (engine == null || targetLocale == null) return;
        try {
            Set<Voice> voices = engine.getVoices();
            if (voices == null || voices.isEmpty()) {
                engine.setLanguage(targetLocale);
                return;
            }
            Voice best = null;
            int bestScore = Integer.MIN_VALUE;
            String wantLang = targetLocale.getLanguage();
            String wantCountry = targetLocale.getCountry();
            for (Voice v : voices) {
                if (v == null || v.getLocale() == null) continue;
                Locale vl = v.getLocale();
                if (!wantLang.equalsIgnoreCase(vl.getLanguage())) continue;
                Set<String> feats = v.getFeatures();
                if (feats != null && feats.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                        && v.isNetworkConnectionRequired()) {
                    continue;
                }
                int score = v.getQuality();
                if (!wantCountry.isEmpty() && wantCountry.equalsIgnoreCase(vl.getCountry())) {
                    score += 250;
                } else if ("IN".equalsIgnoreCase(vl.getCountry())) {
                    score += 180;
                }
                String vName = v.getName() == null ? "" : v.getName().toLowerCase(Locale.US);
                if (vName.contains("neural") || vName.contains("natural") || vName.contains("wavenet")
                        || vName.contains("studio") || vName.contains("-x-")) {
                    score += 120;
                }
                if (v.isNetworkConnectionRequired()) score += 45;
                if (score > bestScore) {
                    bestScore = score;
                    best = v;
                }
            }
            if (best != null) {
                engine.setVoice(best);
            } else {
                engine.setLanguage(targetLocale);
            }
        } catch (Throwable ignored) {
            try { engine.setLanguage(targetLocale); } catch (Throwable ignored2) {}
        }
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                selectBestNaturalTtsVoice(tts, new Locale("hi", "IN"));
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {
                        if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(true);
                        setReactorState(ArcReactorView.State.SPEAKING);
                        if (liveCallActive && (geminiLiveClient == null || !geminiLiveClient.isRunning())) {
                            ttsPulseActive = true;
                            mainHandler.post(ttsPulseRunnable);
                        }
                    }
                    @Override public void onDone(String id) {
                        if (id != null && activeFinalTtsUtteranceId != null && !activeFinalTtsUtteranceId.isEmpty()
                                && !id.equals(activeFinalTtsUtteranceId) && id.startsWith("jarvis_tts_part_")) {
                            return; // More speech chunks remain queued!
                        }
                        ttsPulseActive = false;
                        activeFinalTtsUtteranceId = "";
                        mainHandler.removeCallbacks(ttsPulseRunnable);
                        notifyLiveAudioLevels(0f, 0f);
                        if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(false);
                        setReactorState(liveCallActive ? ArcReactorView.State.LISTENING : ArcReactorView.State.IDLE);
                        if (!liveCallActive && (prefs == null || !prefs.isWakeWordEnabled())) {
                            try { startForegroundSafe(false); } catch (Exception ignored) {}
                        }
                        if ("jarvis_tts".equals(id) && overlayHud != null) overlayHud.scheduleAutoMinimize();
                    }
                    @Override public void onError(String id) {
                        if (id != null && activeFinalTtsUtteranceId != null && !activeFinalTtsUtteranceId.isEmpty()
                                && !id.equals(activeFinalTtsUtteranceId) && id.startsWith("jarvis_tts_part_")) {
                            return;
                        }
                        ttsPulseActive = false;
                        activeFinalTtsUtteranceId = "";
                        mainHandler.removeCallbacks(ttsPulseRunnable);
                        notifyLiveAudioLevels(0f, 0f);
                        if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(false);
                        if (!liveCallActive && (prefs == null || !prefs.isWakeWordEnabled())) {
                            try { startForegroundSafe(false); } catch (Exception ignored) {}
                        }
                        setReactorState(ArcReactorView.State.IDLE);
                    }
                });
            }
        });
    }

    private java.util.List<String> splitSpeechChunks(String fullText) {
        java.util.List<String> chunks = new java.util.ArrayList<>();
        if (fullText == null || fullText.trim().isEmpty()) return chunks;
        String clean = fullText.trim();
        if (clean.length() <= 260) {
            chunks.add(clean);
            return chunks;
        }
        String[] sentences = clean.split("(?<=[।.!?\\n])\\s+");
        StringBuilder cur = new StringBuilder();
        for (String s : sentences) {
            String trimmed = s == null ? "" : s.trim();
            if (trimmed.isEmpty()) continue;
            if (cur.length() > 0 && cur.length() + 1 + trimmed.length() > 260) {
                chunks.add(cur.toString().trim());
                cur.setLength(0);
            }
            if (trimmed.length() > 260) {
                if (cur.length() > 0) {
                    chunks.add(cur.toString().trim());
                    cur.setLength(0);
                }
                int idx = 0;
                while (idx < trimmed.length()) {
                    int end = Math.min(trimmed.length(), idx + 250);
                    if (end < trimmed.length()) {
                        int sp = trimmed.lastIndexOf(' ', end);
                        if (sp > idx + 80) end = sp;
                    }
                    chunks.add(trimmed.substring(idx, end).trim());
                    idx = end;
                }
            } else {
                if (cur.length() > 0) cur.append(' ');
                cur.append(trimmed);
            }
        }
        if (cur.length() > 0) chunks.add(cur.toString().trim());
        return chunks;
    }

    private void speakHindiOrEn(String text, String utteranceId, int queueMode) {
        if (text == null || text.trim().isEmpty() || prefs.isVoiceMuted()) {
            activeFinalTtsUtteranceId = "";
            if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(false);
            return;
        }
        final String clean = cleanSpeechText(text, 2800);
        if (clean.isEmpty()) {
            activeFinalTtsUtteranceId = "";
            if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(false);
            return;
        }
        stopCameraVideoInternal();
        NeuralTtsEngine.stopLivePlayback();
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
        }

        // Primary: Natural Neural HD Voice (ElevenLabs Viraj/Bunty/Laksh -> Zero-Key Edge Neural v2 -> Gemini/OpenAI)
        boolean allowNeural = !"device_tts".equalsIgnoreCase(prefs.getTtsProvider())
                && !"android_tts".equalsIgnoreCase(prefs.getTtsProvider());
        if (allowNeural) {
            ttsExecutor.execute(() -> {
                if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(true);
                setReactorState(ArcReactorView.State.SPEAKING);
                if (liveCallActive) {
                    ttsPulseActive = true;
                    mainHandler.post(ttsPulseRunnable);
                }
                boolean ok = NeuralTtsEngine.speakLiveBlocking(this, prefs, clean, inCarrierCall || liveCallActive, null);
                ttsPulseActive = false;
                mainHandler.removeCallbacks(ttsPulseRunnable);
                notifyLiveAudioLevels(0f, 0f);
                if (ok) {
                    if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(false);
                    setReactorState(liveCallActive ? ArcReactorView.State.LISTENING : ArcReactorView.State.IDLE);
                    if ("jarvis_tts".equals(utteranceId) && overlayHud != null) overlayHud.scheduleAutoMinimize();
                } else {
                    mainHandler.post(() -> speakAndroidTtsFallback(clean, utteranceId, queueMode));
                }
            });
            return;
        }
        speakAndroidTtsFallback(clean, utteranceId, queueMode);
    }

    private void speakAndroidTtsFallback(String text, String utteranceId, int queueMode) {
        if (!ttsReady || tts == null || text == null || text.trim().isEmpty() || prefs.isVoiceMuted()) {
            activeFinalTtsUtteranceId = "";
            if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(false);
            if ("jarvis_tts".equals(utteranceId) && overlayHud != null) overlayHud.scheduleAutoMinimize();
            return;
        }
        boolean hasDevanagari = text.codePoints().anyMatch(cp -> cp >= 0x0900 && cp <= 0x097F);
        Locale targetLocale = hasDevanagari ? new Locale("hi", "IN") : new Locale("en", "IN");
        selectBestNaturalTtsVoice(tts, targetLocale);
        tts.setSpeechRate(prefs.getSpeechRatePct() / 100f);
        tts.setPitch(prefs.getTtsPitchPct() / 100f);
        if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(true);

        java.util.List<String> chunks = splitSpeechChunks(text);
        if (chunks.isEmpty()) {
            activeFinalTtsUtteranceId = "";
            if (wakeWordManager != null) wakeWordManager.setTtsSpeaking(false);
            return;
        }
        String finalId = (utteranceId == null || utteranceId.isEmpty()) ? "jarvis_tts" : utteranceId;
        activeFinalTtsUtteranceId = finalId;
        for (int i = 0; i < chunks.size(); i++) {
            boolean isFirst = (i == 0);
            boolean isLast = (i == chunks.size() - 1);
            String chunkId = isLast ? finalId : ("jarvis_tts_part_" + i);
            int mode = isFirst ? queueMode : TextToSpeech.QUEUE_ADD;
            tts.speak(chunks.get(i), mode, null, chunkId);
        }
    }

    private void processPromptAsync(String prompt, boolean fromVoice) {
        rpcExecutor.execute(() -> {
            PowerManager.WakeLock wl = acquireShortWakeLock("Jarvis:Prompt", 90000L);
            try {
                // Floating Overlay Quick Control Tokens
                if ("__OPEN_BROWSER__".equals(prompt)) {
                    respondAndSpeak(openAppSearchOrUrl("browser", ""), false);
                    return;
                } else if ("__NET_CALL__".equals(prompt)) {
                    JSONObject cr = placeNetVoipCall("webrtc", "", "");
                    respondAndSpeak(cr.optString("message", "Net Call Room तैयार है!"), false);
                    return;
                } else if ("__RENDER_3D__".equals(prompt)) {
                    JSONObject rr = handleJarvisAppControl("render_3d", "", "");
                    respondAndSpeak(rr.optString("message", "Auto3D वीडियो रेंडर शुरू!"), false);
                    return;
                } else if ("__SWITCH_ACCT__".equals(prompt)) {
                    JSONObject sr = switchJarvisAccountNext();
                    respondAndSpeak(sr.optString("message", sr.optString("error", "अकाउंट स्विच हुआ")), false);
                    return;
                } else if (prompt.startsWith("__APP_TAB_")) {
                    String idx = prompt.replace("__APP_TAB_", "").replace("__", "").trim();
                    JSONObject tr = handleJarvisAppControl("open_tab", idx, "");
                    respondAndSpeak(tr.optString("message", "टैब खोल दिया"), false);
                    return;
                }
                String low = prompt.toLowerCase(Locale.US);
                if (!prompt.startsWith("__")) {
                    lastUiGoalHint = prompt;
                    lastUiGoalAtMs = System.currentTimeMillis();
                    if (prefs != null) prefs.autoExtractAndSaveFromTurn(prompt, "");
                }
                setReactorState(ArcReactorView.State.WORKING);

                // -1. Ultra-fast <15ms Voice Tactical Override when Free Fire MAX / shooter is active!
                if (gameAgent != null && gameAgent.isPlaying()) {
                    boolean isTactical = low.contains("fire") || low.contains("head") || low.contains("goli")
                            || low.contains("गोली") || low.contains("हेड") || low.contains("scope") || low.contains("स्कोप")
                            || low.contains("jump") || low.contains("kood") || low.contains("कूद")
                            || low.contains("crouch") || low.contains("baith") || low.contains("बैठ")
                            || low.contains("gloo") || low.contains("ग्लू") || low.contains("reload") || low.contains("रीलोड")
                            || low.contains("medkit") || low.contains("heal") || low.contains("health") || low.contains("हील") || low.contains("मेडकिट")
                            || low.contains("loot") || low.contains("uthao") || low.contains("उठाओ")
                            || low.contains("sprint") || low.contains("bhag") || low.contains("भाग")
                            || low.contains("left") || low.contains("right") || low.contains("180") || low.contains("peeche");
                    boolean isStop = low.contains("stop") || low.contains("band") || low.contains("बंद") || low.contains("रोक");
                    if (isTactical && !isStop) {
                        gameAgent.injectTacticalCommand(prompt);
                        respondAndSpeak("⚡ " + prompt, fromVoice);
                        return;
                    }
                }

                // 0. Auto Teach-to-Skill Learning & Hot Dynamic Skill Trigger ("jo sikhayen wo skills ke taur par save karo")
                if (JarvisDynamicSkillEngine.looksLikeTeachingPrompt(prompt)) {
                    JSONObject lr = JarvisDynamicSkillEngine.autoLearnSkillFromTeaching(this, prompt);
                    if (lr.optBoolean("success", false)) {
                        if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                            geminiLiveClient.sendTextTurn("[New Skill Learned & Active Forever]: " + lr.optString("message", prompt));
                        }
                        respondAndSpeak(lr.optString("message", "✅ नया स्किल सीखकर हमेशा के लिए सेव कर लिया है!"), fromVoice);
                        return;
                    }
                }
                JSONObject matchedSkill = !JarvisDynamicSkillEngine.looksLikeTeachingPrompt(prompt)
                        ? JarvisDynamicSkillEngine.matchSkillByTrigger(this, prompt)
                        : null;
                if (matchedSkill != null && !low.contains("add skill") && !low.contains("स्किल जोड़") && !low.contains("स्किल ऐड")) {
                    JSONObject sr = JarvisDynamicSkillEngine.executeSkill(this, matchedSkill);
                    respondAndSpeak(sr.optString("message", sr.optString("error", "Skill ran")), fromVoice);
                    return;
                }
                if (low.contains("skill add") || low.contains("add skill") || low.contains("स्किल जोड़")
                        || low.contains("स्किल ऐड") || low.contains("नई स्किल")) {
                    String cleanSk = prompt.replaceAll("(?i)(skill\\s*add|add\\s*skill|स्किल\\s*जोड़ो?|स्किल\\s*ऐड\\s*करो?|नई\\s*स्किल|bhai|bro|jarvis|kar\\s*le|karo|कर\\s*लो)", " ")
                            .replaceAll("\\s+", " ").trim();
                    if (!cleanSk.isEmpty()) {
                        JSONObject gh = JarvisDynamicSkillEngine.installFromGitHubCatalog(this, prefs.getTermuxHttpUrl(), cleanSk);
                        if (!gh.optBoolean("success", false)) {
                            gh = JarvisDynamicSkillEngine.addOrUpdateSkill(this, new JSONObject()
                                    .put("name", cleanSk.length() > 42 ? cleanSk.substring(0, 42) : cleanSk)
                                    .put("triggers", cleanSk)
                                    .put("instructions", prompt));
                        }
                        if (gh.optBoolean("success", false) && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                            geminiLiveClient.sendTextTurn("[New Skill Installed & Active Now]: " + gh.optString("message", cleanSk));
                        }
                        respondAndSpeak(gh.optString("message", gh.optString("error", "Skill added")), fromVoice);
                        return;
                    }
                }

                // 0.38 Switch between Direct AGY Voice Mode and Normal Jarvis Mode by voice
                if (low.contains("direct agy off") || low.contains("normal jarvis mode") || low.contains("agy mode band") || low.contains("agy mode off")) {
                    prefs.setDirectAgyVoiceMode(false);
                    respondAndSpeak("Haan bhai, normal mode ON kar diya!", fromVoice);
                    if (liveCallActive) mainHandler.postDelayed(() -> startLiveCall(lastInPhoneCallMode), 900);
                    return;
                }
                if (low.contains("direct agy on") || low.contains("direct agy mode") || low.contains("agy voice mode") || low.contains("सीधे agy से बात")) {
                    prefs.setDirectAgyVoiceMode(true);
                    if (liveCallActive) {
                        mainHandler.post(() -> startLiveCall(lastInPhoneCallMode));
                    } else {
                        respondAndSpeak("Haan bhai, seedha AGY voice mode ON kar diya!", fromVoice);
                    }
                    return;
                }

                // 0.4 Full Battery-Saving Shutdown by Voice ("jarvis band karo", "turn off jarvis")
                if (low.equals("jarvis band") || low.equals("jarvis band karo") || low.equals("jarvis off")
                        || low.equals("turn off jarvis") || low.equals("shutdown jarvis") || low.equals("jarvis so jao")
                        || low.equals("जार्विस बंद") || low.equals("जार्विस बंद करो")) {
                    respondAndSpeak("Thik hai bhai, background me band kar raha hoon.", fromVoice);
                    mainHandler.postDelayed(this::shutdownJarvisCompletely, 1200);
                    return;
                }

                // 0.42 Live Phone Call end voice phrase (check before Direct AGY routing!)
                if (liveCallActive && (low.contains("कॉल काट") || low.contains("call cut") || low.contains("end call")
                    || low.contains("फोन रख") || low.contains("बंद करो कॉल") || low.equals("bye jarvis"))) {
                    mainHandler.post(this::stopLiveCall);
                    return;
                }

                // 0.45 Direct Voice-to-AGY Channel (routes Live Call & Wake-Word speech straight to agy)
                if (prefs.isDirectAgyVoiceMode()) {
                    dispatchDirectAgyVoiceTurn(prompt);
                    return;
                }

                // 0.5 System Settings Control (Wi-Fi, Bluetooth, Brightness, Volume, Torch, DND, Silent, Dark Mode...)
                JSONObject sysRes = JarvisSystemController.tryHandlePrompt(this, prompt);
                if (sysRes != null) {
                    respondAndSpeak(sysRes.optString("message", sysRes.optString("error", "सेटिंग अपडेट हुई")), fromVoice);
                    return;
                }

                // 1. Live Phone Call end voice phrase
                if (liveCallActive && (low.contains("कॉल काट") || low.contains("call cut") || low.contains("end call")
                    || low.contains("फोन रख") || low.contains("बंद करो कॉल") || low.equals("bye jarvis"))) {
                    mainHandler.post(this::stopLiveCall);
                    return;
                }

                // 2. Incoming Call Answer or Explicit Join Active Call ("कॉल उठाओ" / "इस कॉल पर बात कर")
                if (low.contains("call par baat") || low.contains("call pe baat") || low.contains("phone par baat") || low.contains("join call")) {
                    String r = joinActivePhoneCall();
                    respondAndSpeak(r, fromVoice);
                    return;
                }
                if (low.contains("कॉल उठा") || low.contains("फोन उठा") || low.contains("answer call") || low.contains("receive call")) {
                    String r = answerPhoneCallWithSpeaker();
                    respondAndSpeak(r, fromVoice);
                    return;
                }

                // 3. Outgoing Phone Call + Scripted Message ("राहुल को कॉल करके बोल दो ...", "call mom and tell ...")
                Matcher callTellHi = Pattern.compile(
                        "(?i)^(.+?)\\s+(?:को\\s+|ko\\s+)?(?:कॉल|फोन|call|phone|dial)\\s+(?:कर\\s*के|लगा\\s*के|लगाकर|करके|laga\\s*ke|kar\\s*ke|karke|lagakar|and|aur)\\s+(?:ये\\s+|ye\\s+)?(?:बोल\\s*(?:देना|दो|ना)?|कह\\s*(?:देना|दो|ना)?|बता\\s*(?:देना|दो|ना)?|bol(?:na|\\s*de(?:na)?|\\s*do)?|kah(?:na|\\s*de(?:na)?|\\s*do)?|bata(?:na|\\s*de(?:na)?|\\s*do)?|tell(?:\\s+(?:him|her|them))?|say)(?:\\s+(?:कि|की|ki|that))?\\s+(.+)$"
                ).matcher(prompt.trim());
                if (callTellHi.find() && !low.contains("jarvis को")) {
                    String target = callTellHi.group(1).replaceAll("(?i)(jarvis|जार्विस|bhai|bro|please|जरा)", "").trim();
                    String msg = callTellHi.group(2).trim();
                    if (!target.isEmpty()) {
                        String r = placePhoneCall(target, msg);
                        respondAndSpeak(r, fromVoice);
                        return;
                    }
                }
                if (!inCarrierCall && (low.contains("कॉल लगा") || low.contains("फोन लगा")
                    || ((low.contains("कॉल कर") || low.contains("फोन कर")) && !low.contains("बात") && !low.contains("कर सक"))
                    || low.startsWith("call ") || low.startsWith("dial ")) && !low.contains("jarvis को")) {
                    String target = prompt.replaceAll("(?i)(कॉल|लगाओ|करो|फोन|पर|को|call|dial|please|jarvis|जार्विस)", " ").replaceAll("\\s+", " ").trim();
                    if (!target.isEmpty() && !target.equalsIgnoreCase("me") && !target.equalsIgnoreCase("par baat karo")) {
                        String r = placePhoneCall(target, "");
                        respondAndSpeak(r, fromVoice);
                        return;
                    }
                }

                // 3.2 Direct WhatsApp / SMS Messaging ("राहुल को व्हाट्सऐप / मैसेज कर दो ...", "message Rahul hello")
                Matcher koMsgM = Pattern.compile(
                        "(?i)^(.+?)\\s+(?:को\\s+|ko\\s+)(?:व्हाट्सऐप|वाट्सएप|whatsapp|sms|मैसेज|message|msg|text)\\s*(?:पर\\s+|पे\\s+|में\\s+|par\\s+|pe\\s+|me\\s+)?(?:कर\\s*के\\s*|करके\\s*|भेज\\s*(?:देना|दो|ना)?|कर\\s*(?:देना|दो|ना)?|send|likh\\s*do|लिख\\s*दो|बोल\\s*दो)?(?:\\s*(?:कि|की|ki|that|:|-))?\\s*(.+)$"
                ).matcher(prompt.trim());
                if (koMsgM.find()) {
                    String tgt = koMsgM.group(1).replaceAll("(?i)(jarvis|जार्विस|bhai|bro|please|ye|ये|isko|इसको|usse|उसे)", "").trim();
                    String bodyTxt = koMsgM.group(2).trim();
                    String plat = (low.contains("sms") || low.contains("एसएमएस")) ? "sms" : "whatsapp";
                    if (!tgt.isEmpty() && !bodyTxt.isEmpty()) {
                        JSONObject mr = sendDirectMessage(tgt, bodyTxt, plat);
                        respondAndSpeak(mr.optString("message", mr.optString("error", "मैसेज भेजा गया।")), fromVoice);
                        return;
                    }
                }
                Matcher prefixMsgM = Pattern.compile("(?i)^(?:whatsapp|sms|message|msg)\\s+(?:to\\s+)?(\\+?\\d{7,15}|\\S+)\\s+(?:ko\\s+|par\\s+)?(.+)$").matcher(prompt.trim());
                if (prefixMsgM.find()) {
                    String tgt = prefixMsgM.group(1).trim();
                    String bodyTxt = prefixMsgM.group(2).trim();
                    String plat = low.startsWith("sms") ? "sms" : "whatsapp";
                    JSONObject mr = sendDirectMessage(tgt, bodyTxt, plat);
                    respondAndSpeak(mr.optString("message", mr.optString("error", "मैसेज प्रोसेस हुआ।")), fromVoice);
                    return;
                }

                // 3.5 AI Screen-Vision Game Player ("Ludo / Chess / Free Fire training khelo", "game band karo")
                JSONObject gIntent = JarvisGameAgent.parseGameIntent(prompt);
                if (gIntent != null) {
                    JSONObject gr = handleGameControlTool(
                            gIntent.optString("action", "start_play"),
                            gIntent.optString("game", ""),
                            gIntent.optString("goal", prompt));
                    String reply = gr.optBoolean("success", false)
                            ? gr.optString("message", "🎮 गेम शुरू!")
                            : gr.optString("error", "गेम शुरू करने में दिक्कत आई।");
                    respondAndSpeak(reply, fromVoice);
                    return;
                }

                // 4. Local Accessibility Quick Screen / Gesture Commands
                if (low.contains("स्क्रीन पढ़") || low.contains("स्क्रीन पर क्या") || low.contains("read screen")) {
                    JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                    String s = acc != null ? acc.readCompactScreenSummary(16) : "कृपया Accessibility परमिशन चालू करें।";
                    respondAndSpeak(s, fromVoice);
                    return;
                }
                if (low.contains("नीचे स्क्रॉल") || low.contains("नीचे स्वाइप") || low.contains("scroll down") || low.contains("swipe up")) {
                    JSONObject r = execAccAction(new JSONObject().put("action", "swipe").put("direction", "up"));
                    respondAndSpeak(r.optBoolean("success") ? "नीचे स्क्रॉल कर दिया।" : r.optString("error", "Accessibility चालू करें"), fromVoice);
                    return;
                }
                if (low.contains("ऊपर स्क्रॉल") || low.contains("ऊपर स्वाइप") || low.contains("scroll up") || low.contains("swipe down")) {
                    JSONObject r = execAccAction(new JSONObject().put("action", "swipe").put("direction", "down"));
                    respondAndSpeak(r.optBoolean("success") ? "ऊपर स्क्रॉल कर दिया।" : r.optString("error", "Accessibility चालू करें"), fromVoice);
                    return;
                }
                if (low.equals("बैक") || low.equals("back") || low.contains("पीछे जाओ")) {
                    JSONObject r = execAccAction(new JSONObject().put("action", "global_action").put("globalAction", "back"));
                    respondAndSpeak(r.optBoolean("success") ? "पीछे आ गए।" : r.optString("error", "Accessibility चालू करें"), fromVoice);
                    return;
                }
                if (low.equals("होम") || low.equals("home") || low.contains("होम स्क्रीन")) {
                    JSONObject r = execAccAction(new JSONObject().put("action", "global_action").put("globalAction", "home"));
                    respondAndSpeak(r.optBoolean("success") ? "होम स्क्रीन खुल गई।" : r.optString("error", "Accessibility चालू करें"), fromVoice);
                    return;
                }
                Matcher tapM = Pattern.compile("^(?:tap|click|press|टैप|दबाओ|दबा|क्लिक)\\s+(.+)$", Pattern.CASE_INSENSITIVE).matcher(prompt.trim());
                if (tapM.find()) {
                    JSONObject r = execAccAction(new JSONObject().put("action", "tap").put("text", tapM.group(1).trim()));
                    respondAndSpeak(r.optBoolean("success") ? (tapM.group(1).trim() + " पर टैप कर दिया।") : r.optString("error", "बटन नहीं मिला"), fromVoice);
                    return;
                }
                Matcher typeM = Pattern.compile("^(?:type|write|लिखो|टाइप\\s*करो|टाइप)\\s+(.+)$", Pattern.CASE_INSENSITIVE).matcher(prompt.trim());
                if (typeM.find()) {
                    String toType = typeM.group(1).trim();
                    JSONObject r = execAccAction(new JSONObject().put("action", "type_text").put("text", toType).put("submit", false));
                    respondAndSpeak(r.optBoolean("success") ? ("लिख दिया: " + toType) : r.optString("error", "इनपुट बॉक्स नहीं मिला"), fromVoice);
                    return;
                }
                if (low.contains("youtube") && (low.contains("search") || low.contains("सर्च") || low.contains("खोज") || low.contains("चला") || low.contains("देख"))) {
                    String q = prompt.replaceAll("(?i)(youtube|यूट्यूब|par|pe|on|mein|me|search|karo|करो|खोजो|चलाओ|सर्च|लगाओ|please|jarvis)", " ").replaceAll("\\s+", " ").trim();
                    if (!q.isEmpty()) {
                        String msg = openAppSearchOrUrl("youtube", q);
                        respondAndSpeak(msg, fromVoice);
                        return;
                    }
                }
                if ((low.contains("maps") || low.contains("मैप") || low.contains("रास्ता")) && (low.contains("search") || low.contains("सर्च") || low.contains("दिखा"))) {
                    String q = prompt.replaceAll("(?i)(google\\s*maps|maps|मैप|par|pe|on|mein|me|search|karo|करो|खोजो|दिखाओ|सर्च|रास्ता)", " ").replaceAll("\\s+", " ").trim();
                    if (!q.isEmpty()) {
                        respondAndSpeak(openAppSearchOrUrl("maps", q), fromVoice);
                        return;
                    }
                }
                Matcher searchM = Pattern.compile("^(?:search|find|google|सर्च\\s*करो|खोजो|ढूँढो|गूगल\\s*करो)\\s+(.+)$", Pattern.CASE_INSENSITIVE).matcher(prompt.trim());
                if (searchM.find()) {
                    String q = searchM.group(1).trim();
                    JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                    if (acc != null && !low.contains("google") && !low.contains("web") && !low.contains("गूगल")) {
                        JSONObject screenRes = acc.readScreen(10);
                        String activePkg = screenRes.optString("packageName", "");
                        if (!activePkg.isEmpty() && !activePkg.equals(getPackageName())) {
                            JSONObject sr = execAccAction(new JSONObject().put("action", "search_on_screen").put("text", q).put("submit", true));
                            if (sr.optBoolean("success", false)) {
                                respondAndSpeak("स्क्रीन पर \"" + q + "\" सर्च कर दिया।", fromVoice);
                                return;
                            }
                        }
                    }
                    JSONObject ws = performSmartWebSearch(q);
                    String ans = ws.optString("summary", "");
                    if (!ans.isEmpty()) {
                        respondAndSpeak(ans, fromVoice);
                        return;
                    }
                    respondAndSpeak(openAppSearchOrUrl("google", q), fromVoice);
                    return;
                }
                if (low.contains("video call") || low.contains("camera on") || low.contains("कैमरा चालू")
                        || low.contains("कैमरा ऑन") || low.contains("वीडियो कॉल")) {
                    boolean front = low.contains("front") || low.contains("selfie") || low.contains("आगे") || low.contains("फ्रंट");
                    if (!liveCallActive) startLiveCall(false, !voiceSessionVisible);
                    JSONObject cr = toggleCameraVideoInternal(true, front);
                    respondAndSpeak(cr.optString("message", "📹 Live Video Camera चालू हो गया!"), fromVoice);
                    return;
                }
                if (low.contains("flip camera") || low.contains("camera badlo") || low.contains("कैमरा बदलो")) {
                    JSONObject cr = flipCameraVideoInternal();
                    respondAndSpeak(cr.optString("message", "🔄 कैमरा बदल दिया!"), fromVoice);
                    return;
                }
                if (low.contains("camera band") || low.contains("camera off") || low.contains("कैमरा बंद") || low.contains("video band")) {
                    JSONObject cr = toggleCameraVideoInternal(false, cameraFrontFacing);
                    respondAndSpeak(cr.optString("message", "📷 कैमरा बंद कर दिया।"), fromVoice);
                    return;
                }
                if (low.contains("screen watch band") || low.contains("स्क्रीन देखना बंद") || low.contains("stop watching screen")) {
                    prefs.setAlwaysWatchScreen(false);
                    stopContinuousScreenWatch();
                    respondAndSpeak("ठीक है, बैकग्राउंड लगातार स्क्रीन देखना बंद कर दिया है।", fromVoice);
                    return;
                }
                if (low.contains("screen watch") || low.contains("poore time screen") || low.contains("हमेशा स्क्रीन देख") || low.contains("लगातार स्क्रीन देख")) {
                    prefs.setAlwaysWatchScreen(true);
                    if (liveCallActive && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                        startContinuousScreenWatch();
                    }
                    respondAndSpeak("👁️ Always-On स्क्रीन विज़न चालू है — अब मैं पूरे समय स्क्रीन देखता रहूँगा!", fromVoice);
                    return;
                }
                if (low.contains("mini browser") || low.contains("jarvis browser") || low.contains("मिनी ब्राउज़र") || low.contains("ब्राउज़र खोल")) {
                    String q = prompt.replaceAll("(?i)(mini\\s*browser|jarvis\\s*browser|browser|मिनी\\s*ब्राउज़र|ब्राउज़र|mein|me|on|par|open|launch|kholo|खोलो|चलाओ|jarvis|जार्विस)", " ")
                            .replaceAll("\\s+", " ").trim();
                    respondAndSpeak(openAppSearchOrUrl("browser", q.isEmpty() ? "https://www.google.com" : q), fromVoice);
                    return;
                }
                if (low.startsWith("long mission") || low.startsWith("long task") || low.contains("बड़ा काम")
                        || (low.contains("agy") && low.contains("discuss"))) {
                    String goal = prompt.replaceFirst("(?i)^(?:long\\s*mission|long\\s*task|बड़ा\\s*काम)\\s*[:\\-]?\\s*", "").trim();
                    if (!goal.isEmpty()) {
                        JSONObject mr = executeTermuxToolBlocking("jarvis_long_mission",
                                new JSONObject().put("action", "start").put("goal", goal).put("maxRounds", 4), 15000);
                        respondAndSpeak(mr.optString("message", mr.optString("error", "Long Mission started")), fromVoice);
                        return;
                    }
                }
                if (low.equals("enter") || low.equals("submit") || low.contains("एंटर दबा")) {
                    JSONObject r = execAccAction(new JSONObject().put("action", "press_enter"));
                    respondAndSpeak(r.optBoolean("success") ? "सर्च/एंटर दबा दिया।" : "सबमिट बटन नहीं मिला", fromVoice);
                    return;
                }
                if (low.contains("bank mode") || low.contains("बैंक मोड") || low.contains("paytm mode")) {
                    enterBankSafeMode("manual", false);
                    return;
                }
                Matcher openM = Pattern.compile("^(?:open|launch|खोलो|चलाओ)\\s+(.+)$", Pattern.CASE_INSENSITIVE).matcher(prompt.trim());
                if (openM.find()) {
                    String appArg = openM.group(1).trim();
                    String appArgLow = appArg.toLowerCase(Locale.US);
                    boolean looksBank = appArgLow.contains("paytm") || appArgLow.contains("phonepe") || appArgLow.contains("gpay")
                            || appArgLow.contains("google pay") || appArgLow.contains("bhim") || appArgLow.contains("yono")
                            || appArgLow.contains("hdfc") || appArgLow.contains("icici") || appArgLow.contains("kotak")
                            || appArgLow.contains("cred") || appArgLow.contains("upi") || appArgLow.contains("navi")
                            || JarvisAccessibilityService.isBankingOrPaymentPackage(appArgLow);
                    if (looksBank && prefs.isAutoBankShieldEnabled()) {
                        launchBankAppSafely(appArg);
                        respondAndSpeak("🏦 सुरक्षित मोड में " + appArg + " खोल रहा हूँ (Accessibility पहले पॉज़ कर दी है)।", fromVoice);
                        return;
                    }
                    JSONObject r = launchAppByTarget(appArg);
                    String launchedPkg = r.optString("packageName", "");
                    if (JarvisAccessibilityService.isBankingOrPaymentPackage(launchedPkg) && prefs.isAutoBankShieldEnabled()) {
                        enterBankSafeMode(launchedPkg, true);
                    }
                    respondAndSpeak(r.optBoolean("success") ? (appArg + " खोल दिया।") : r.optString("error", "ऐप नहीं मिला"), fromVoice);
                    return;
                }

                // 5. AntiGravity CLI / Termux Code & Multi-Account / Self-Update Delegation (auto-wakes & auto-login!)
                boolean isAgyTask = low.startsWith("@agy") || low.startsWith("/agy")
                    || low.startsWith("agy ") || low.contains("antigravity")
                    || low.contains("एंटी ग्रेविटी") || low.contains("एंटीग्रेविटी")
                    || low.contains("अपना ऐप अपडेट") || low.contains("ऐप में बदलाव") || low.contains("टर्मक्स");
                if (isAgyTask) {
                    String cleanPrompt = prompt.replaceFirst("(?i)^(@agy|/agy|agy)\\s*", "").trim();
                    boolean wantsAddAcct = low.contains("add account") || low.contains("new account")
                            || low.contains("दूसरा अकाउंट") || low.contains("नया अकाउंट") || low.contains("dusra account");
                    boolean wantsSwitchAcct = low.contains("switch account") || low.contains("अकाउंट बदल") || low.contains("account change");
                    boolean wantsEnableOnly = !wantsAddAcct && !wantsSwitchAcct && (low.contains("on ") || low.contains("ऑन") || low.contains("connect")
                            || low.contains("start") || low.contains("शुरू") || low.contains("चालू") || low.contains("login"))
                            && !low.contains("apk") && !low.contains("code") && !low.contains("अपडेट");
                    boolean wantsSelfUpdate = low.contains("अपना ऐप") || low.contains("इसी ऐप") || low.contains("apk") || low.contains("अपडेट");
                    String agyAct = wantsAddAcct ? "add_account" : (wantsSwitchAcct ? "switch_account" : (wantsEnableOnly ? "enable_or_login" : "run"));
                    JSONObject agRes = wakeAndDispatchAntiGravity(agyAct, cleanPrompt, "", "", wantsSelfUpdate, "");
                    respondAndSpeak(agRes.optString("message", agRes.optString("error", "AntiGravity को कमांड भेज दी है।")), fromVoice);
                    return;
                }

                // 6. Auto-Upload immediate voice shortcut ("ऑटो अपलोड कर दो")
                if ((low.contains("auto upload") || low.contains("ऑटो अपलोड")) && !low.contains("दिन") && !low.contains("बजे")) {
                    Intent ap = new Intent(this, AutoPilotService.class);
                    ap.putExtra("auto_upload", true);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(ap);
                    else startService(ap);
                    respondAndSpeak("बिल्कुल, बैकग्राउंड में Auto-Pilot वीडियो बनाकर सोशल मीडिया पर अपलोड कर रहा हूँ।", fromVoice);
                    return;
                }

                // 6.5 Zero-LLM Instant Voice/Action Fast-Paths ("bolun aur kaam done")
                if ((low.contains("api nikal") || low.contains("api key nikal") || low.contains("token nikal")
                        || low.contains("extract api") || low.contains("api निकाल") || low.contains("api लाओ")
                        || (low.contains("iski api") && low.contains("nikal")))
                        && !low.contains("kya hoti")) {
                    String detectedProv = "";
                    for (String cand : new String[]{"gemini", "aistudio", "groq", "openrouter", "github", "vercel",
                            "openai", "deepseek", "huggingface", "elevenlabs", "cerebras", "nvidia", "mistral",
                            "anthropic", "pexels", "pixabay", "perplexity", "together"}) {
                        if (low.contains(cand)) { detectedProv = cand; break; }
                    }
                    JSONObject er = handleExtractApiFromBrowser(new JSONObject().put("provider", detectedProv).put("save_key", true));
                    respondAndSpeak(er.optString("message", er.optString("error", "🌐 Browser में API Key निकाल रहा हूँ।")), fromVoice);
                    return;
                }
                if (low.contains("deploy status") || low.contains("github status") || low.contains("vercel status")) {
                    JSONObject dr = handleCloudDeployTool(new JSONObject().put("action", "status"));
                    respondAndSpeak(dr.optString("message", dr.toString()), fromVoice);
                    return;
                }
                if (low.matches(".*\\b(time|samay|baje|baja|date|tarikh|tareekh)\\b.*") || low.contains("कितने बजे") || low.contains("समय") || low.contains("तारीख")) {
                    String nowStr = new java.text.SimpleDateFormat("hh:mm a, EEEE dd MMM yyyy", Locale.getDefault()).format(new java.util.Date());
                    respondAndSpeak("🕒 अभी समय " + nowStr + " है।", fromVoice);
                    return;
                }
                if (low.contains("battery") || low.contains("बैटरी") || low.contains("charge kitna")) {
                    JSONObject dev = getNativeDeviceStatus();
                    int bat = dev.optInt("batteryPct", -1);
                    boolean chg = dev.optBoolean("charging", false);
                    respondAndSpeak("🔋 बैटरी " + bat + "% है" + (chg ? " (चार्जिंग चालू)।" : "।"), fromVoice);
                    return;
                }
                if (low.contains("gaana chalao") || low.contains("play music") || low.equals("play song")) {
                    JSONObject mr = JarvisSystemController.dispatchMediaControl(this, "play");
                    respondAndSpeak(mr.optString("message", "🎵 म्यूज़िक चला दिया।"), fromVoice);
                    return;
                }
                if (low.contains("next song") || low.contains("agla gaana") || low.contains("अगला गाना")) {
                    JSONObject mr = JarvisSystemController.dispatchMediaControl(this, "next");
                    respondAndSpeak(mr.optString("message", "⏭️ अगला गाना चलाया।"), fromVoice);
                    return;
                }
                if (low.contains("previous song") || low.contains("pichhla gaana") || low.contains("पिछला गाना")) {
                    JSONObject mr = JarvisSystemController.dispatchMediaControl(this, "previous");
                    respondAndSpeak(mr.optString("message", "⏮️ पिछला गाना चलाया।"), fromVoice);
                    return;
                }
                if (low.contains("pause music") || low.contains("gaana roko") || low.contains("music band")) {
                    JSONObject mr = JarvisSystemController.dispatchMediaControl(this, "pause");
                    respondAndSpeak(mr.optString("message", "⏸️ म्यूज़िक रोक दिया।"), fromVoice);
                    return;
                }
                if ((low.contains("yaad rakh") || low.contains("remember ") || low.contains("याद रख") || low.contains("bhoolna mat"))
                        && !low.contains("kya yaad")) {
                    String fact = prompt.replaceAll("(?i)(yaad\\s*rakh(?:na)?|remember(?:\\s+that)?|याद\\s*रखना?|bhoolna\\s*mat|bhai|bro|jarvis|जार्विस)", " ")
                            .replaceAll("\\s+", " ").trim();
                    if (!fact.isEmpty()) {
                        JSONObject mr = handleJarvisMemoryTool(new JSONObject().put("action", "save").put("fact", fact));
                        respondAndSpeak(mr.optString("message", "🧠 याद रख लिया!"), fromVoice);
                        return;
                    }
                }
                if ((low.contains("memory") || low.contains("yaad") || low.contains("pichle") || low.contains("pehle") || low.contains("मेमोरी"))
                        && (low.contains("dikhao") || low.contains("batao") || low.contains("kya") || low.contains("list") || low.contains("recall"))
                        && !low.contains("yaad rakh")) {
                    JSONObject mr = handleJarvisMemoryTool(new JSONObject().put("action", "recall").put("query", prompt));
                    respondAndSpeak(mr.optString("message", "मेमोरी पढ़ रहा हूँ"), fromVoice);
                    return;
                }
                if ((low.contains("notification") || low.contains("नोटिफिकेशन")) && (low.contains("padh") || low.contains("read") || low.contains("bata") || low.contains("show") || low.contains("dikha"))) {
                    JSONObject nr = JarvisSystemController.readNotifications(this, "", 6, true);
                    respondAndSpeak(nr.optString("summary", nr.optString("message", nr.optString("error", "कोई नया नोटिफिकेशन नहीं।"))), fromVoice);
                    return;
                }

                // 7. Google AI Studio Main Brain (StudioAssistant — handles general conversation, multi-day campaigns, date queues, songs, scripts, videos!)
                StoryScript cur = StoryScript.fromSavedOrBank(prefs);
                String aiPrompt = (inCarrierCall || (liveCallActive && lastInPhoneCallMode))
                        ? ("[ACTIVE SPEAKERPHONE CALL" + (!lastIncomingNumber.isEmpty() ? (" with " + lastIncomingNumber) : (!pendingCallTarget.isEmpty() ? (" with " + pendingCallTarget) : "")) + " — Reply in 1-2 short natural conversational Hindi/Hinglish sentences as a polite phone assistant speaking aloud. No markdown/bullets.] Caller said: " + prompt)
                        : prompt;
                StudioAssistant.ChatOutcome out = StudioAssistant.ask(this, prefs, cur, aiPrompt);
                if (out.triggerAutoPilotNow) {
                    Intent ap = new Intent(this, AutoPilotService.class);
                    ap.putExtra("auto_upload", true);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(ap);
                    else startService(ap);
                } else if (out.triggerRender) {
                    VideoRenderer2D.RenderResult rr = VideoRenderer2D.render(this, prefs, out.updatedScript, null);
                    out.replyText = (out.replyText == null ? "" : out.replyText + " ") + "वीडियो तैयार होकर वॉल्ट में सेव हो गया: " + rr.mp4File.getName();
                }

                OAuthManager.notifyAuthChanged(this);
                String reply = (out.replyText != null && !out.replyText.isEmpty()) ? out.replyText : "हो गया।";
                respondAndSpeak(reply, fromVoice);
            } catch (Exception e) {
                setReactorState(ArcReactorView.State.ERROR);
                respondAndSpeak("दिक्कत आई: " + e.getMessage(), fromVoice);
            } finally {
                releaseWakeLock(wl);
            }
        });
    }

    private JSONObject parseToolArgsObject(JSONObject args) {
        try {
            if (args.has("args_json") && !args.optString("args_json", "").trim().isEmpty()) {
                return new JSONObject(args.optString("args_json", "{}"));
            }
            if (args.optJSONObject("args") != null) {
                return args.optJSONObject("args");
            }
        } catch (Exception ignored) {}
        return new JSONObject();
    }

    private JSONObject executeTermuxToolBlocking(String toolName, JSONObject tArgs, int timeoutMs) {
        try {
            String baseUrl = resolveActiveCoreUrlOrWake(this, true);
            if (baseUrl.isEmpty()) baseUrl = prefs.getTermuxHttpUrl();
            HttpJson.Resp tr = HttpJson.postJson(
                    baseUrl + "/api/tools/exec",
                    null,
                    new JSONObject().put("name", toolName).put("args", tArgs == null ? new JSONObject() : tArgs).toString(),
                    timeoutMs);
            if (!tr.ok || tr.body == null) {
                return err("Termux jarvis-core (" + toolName + ") offline: " + tr.error);
            }
            return new JSONObject(tr.body);
        } catch (Exception e) {
            return err("Tool error (" + toolName + "): " + e.getMessage());
        }
    }

    private static String cleanSpeechText(String reply, int maxChars) {
        if (reply == null) return "";
        String clean = reply
                .replaceAll("(?is)<think(?:ing|ought)?>[\\s\\S]*?</think(?:ing|ought)?>", " ")
                .replaceAll("(?is)<think(?:ing|ought)?>[\\s\\S]*$", " ")
                .replaceAll("(?im)^\\s*(?:\\*{0,2}(?:thinking(?:\\s+process)?|thought(?:\\s+for\\s+[\\w.]+)?|internal\\s+reasoning|reasoning|analysis)\\*{0,2})\\s*[:：\\-—].*$", " ")
                .replaceAll("(?im)^\\s*(?:\\[?(?:⚡|✓)\\s*tool:.*|stream input.*|error:\\s*logging before.*)$", " ")
                .replaceAll("```[\\s\\S]*?```", " कोड तैयार है। ")
                .replaceAll("https?://\\S+", " ")
                .replaceAll("[#*_`>|]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        clean = clean.replaceFirst("(?i)^(?:sure!|certainly!|of course!|let me check[^.।!?]*[.।!?]\\s*|i will now[^.।!?]*[.।!?]\\s*)+", "").trim();
        if (clean.length() > maxChars) clean = clean.substring(0, maxChars);
        return clean;
    }

    private void respondAndSpeak(String reply, boolean fromVoice) {
        String cleanForSpeech = cleanSpeechText(reply, 3200);

        if (overlayHud != null && !voiceSessionVisible && (fromVoice || overlayHud.isShowing())) {
            overlayHud.appendJarvisReply(reply);
        }
        notifyLiveCallState("bot", reply);
        if (liveCallActive || fromVoice) {
            speakHindiOrEn(cleanForSpeech, liveCallActive ? "jarvis_call_tts" : "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
            if (!liveCallActive && overlayHud != null && (prefs == null || prefs.isVoiceMuted())) {
                overlayHud.scheduleAutoMinimize();
            }
        } else {
            setReactorState(ArcReactorView.State.IDLE);
        }
    }

    private JSONObject execAccAction(JSONObject args) {
        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
        JSONObject err = new JSONObject();
        try {
            if (acc == null) {
                err.put("success", false);
                err.put("error", "Accessibility सर्विस चालू नहीं है");
                return err;
            }
            return acc.performAction(args);
        } catch (Exception e) {
            try { err.put("success", false); err.put("error", e.getMessage()); } catch (Exception ignored) {}
            return err;
        }
    }

    private String[] resolveContactPhone(String target) {
        String cleanTarget = target == null ? "" : target.trim();
        String number = cleanTarget.replaceAll("[^0-9+*#]", "");
        String display = cleanTarget;
        if (number.length() < 6 && !cleanTarget.isEmpty()
                && checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            try (Cursor c = getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                    new String[]{"%" + cleanTarget + "%"}, null)) {
                if (c != null && c.moveToFirst()) {
                    display = c.getString(0);
                    number = c.getString(1);
                }
            } catch (Exception ignored) {}
            if ((number == null || number.replaceAll("[^0-9]", "").length() < 5) && cleanTarget.contains(" ")) {
                String firstTok = cleanTarget.split("\\s+")[0];
                try (Cursor c = getContentResolver().query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                        new String[]{"%" + firstTok + "%"}, null)) {
                    if (c != null && c.moveToFirst()) {
                        display = c.getString(0);
                        number = c.getString(1);
                    }
                } catch (Exception ignored) {}
            }
        }
        return new String[]{display == null ? cleanTarget : display, number == null ? "" : number.trim()};
    }

    public String placePhoneCall(String target) {
        return placePhoneCall(target, "");
    }

    public String placePhoneCall(String target, String messageToDeliver) {
        String[] resolved = resolveContactPhone(target);
        String display = resolved[0];
        String number = resolved[1];
        if (number.isEmpty()) {
            return target + " का नंबर नहीं मिला। कृपया नंबर बोलें या Contacts परमिशन दें।";
        }
        String msg = messageToDeliver == null ? "" : messageToDeliver.trim();
        if (!msg.isEmpty()) {
            pendingCallMessage = msg;
            pendingCallTarget = display;
            pendingCallAtMs = System.currentTimeMillis();
        } else {
            pendingCallMessage = "";
            pendingCallTarget = display;
            pendingCallAtMs = 0L;
        }
        boolean canCall = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        Intent i = new Intent(canCall ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        speakerActive = true;
        applySpeakerAudio(true);
        return !msg.isEmpty()
                ? (display + " (" + number + ") को कॉल लगाया है—कॉल उठते ही स्पीकरफोन पर बोल दूंगा: \"" + msg + "\"")
                : (display + " (" + number + ") को कॉल लगाया जा रहा है और स्पीकर ऑन कर दिया है।");
    }

    public JSONObject sendDirectMessage(String target, String message, String rawPlatform) {
        JSONObject out = new JSONObject();
        try {
            String msg = message == null ? "" : message.trim();
            if (msg.isEmpty()) return err("मैसेज का टेक्स्ट खाली है।");
            String plat = rawPlatform == null ? "auto" : rawPlatform.trim().toLowerCase(Locale.US);
            String[] resolved = resolveContactPhone(target);
            String display = resolved[0];
            String number = resolved[1];
            String digits = number.replaceAll("[^0-9]", "");
            if (digits.length() == 11 && digits.startsWith("0")) digits = "91" + digits.substring(1);
            else if (digits.length() == 10) digits = "91" + digits;

            String waPkg = isPkgInstalled("com.whatsapp") ? "com.whatsapp"
                    : (isPkgInstalled("com.whatsapp.w4b") ? "com.whatsapp.w4b" : "");

            if (!"sms".equals(plat) && !waPkg.isEmpty()) {
                if (digits.length() >= 10) {
                    Intent wa = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://api.whatsapp.com/send?phone=" + digits + "&text=" + Uri.encode(msg)));
                    wa.setPackage(waPkg);
                    wa.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(wa);
                    Thread.sleep(1600);
                    JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                    if (acc != null) {
                        JSONObject tap = acc.performAction(new JSONObject().put("action", "tap").put("text", "Send"));
                        if (!tap.optBoolean("success", false)) {
                            Thread.sleep(900);
                            tap = acc.performAction(new JSONObject().put("action", "tap").put("text", "भेजें"));
                        }
                        if (tap.optBoolean("success", false)) {
                            return out.put("success", true).put("message", "✅ WhatsApp पर " + display + " को मैसेज भेज दिया: \"" + msg + "\"");
                        }
                    }
                    return out.put("success", true).put("message", "💬 WhatsApp चैट (" + display + ") में मैसेज भर दिया है—बस Send दबा दें (ऑटो-Send के लिए Accessibility चालू करें)।");
                } else if (gameAgent != null && JarvisAccessibilityService.getInstance() != null) {
                    return handleUniversalScreenTask("WhatsApp",
                            "Search for contact/group named '" + target + "', open the chat, type exact message '" + msg + "', and tap the Send button.");
                }
            }

            if (digits.length() >= 7) {
                Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)));
                sms.putExtra("sms_body", msg);
                sms.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(sms);
                Thread.sleep(1400);
                JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                if (acc != null) {
                    JSONObject tap = acc.performAction(new JSONObject().put("action", "tap").put("text", "Send"));
                    if (!tap.optBoolean("success", false)) {
                        acc.performAction(new JSONObject().put("action", "tap").put("text", "SMS"));
                    }
                }
                return out.put("success", true).put("message", "📩 SMS ऐप में " + display + " के लिए मैसेज तैयार/भेज दिया: \"" + msg + "\"");
            }
            return err(target + " का नंबर या WhatsApp चैट नहीं मिला। कृपया नंबर बताएं या Accessibility ऑन रखें।");
        } catch (Exception e) {
            return err("मैसेज भेजने में दिक्कत आई: " + e.getMessage());
        }
    }

    private boolean isPkgInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private JSONObject dispatchJarvisOsCoderTask(String prompt, String cwd, String modelId, boolean openUi) {
        try {
            PackageManager pm = getPackageManager();
            boolean installed = false;
            try {
                pm.getPackageInfo(JARVIS_OS_PKG, 0);
                installed = true;
            } catch (Exception ignored) {}
            if (!installed) {
                return err("JarvisOS Coder ऐप (com.israil.jarvisos) फोन में इंस्टॉल नहीं है—पहले JarvisOS APK इंस्टॉल करें।");
            }
            if (prompt == null || prompt.trim().isEmpty()) {
                Intent launch = pm.getLaunchIntentForPackage(JARVIS_OS_PKG);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    return new JSONObject().put("success", true).put("message", "💻 अलग JarvisOS Coder ऐप खोल दिया है।");
                }
                return err("JarvisOS launch intent unavailable");
            }
            String taskId = "jv_" + System.currentTimeMillis();
            Intent br = new Intent(ACTION_JARVIS_OS_CODER_TASK);
            br.setPackage(JARVIS_OS_PKG);
            br.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            br.putExtra("task_id", taskId);
            br.putExtra("prompt", prompt.trim());
            if (cwd != null && !cwd.isEmpty()) br.putExtra("cwd", cwd);
            if (modelId != null && !modelId.isEmpty()) br.putExtra("model_id", modelId);
            br.putExtra("open_ui", openUi);
            br.putExtra("source_pkg", getPackageName());
            br.putExtra("callback_action", ACTION_CODER_RESULT);
            sendBroadcast(br);
            return new JSONObject()
                    .put("success", true)
                    .put("taskId", taskId)
                    .put("message", "💻 JarvisOS Coder को कमांड भेज दी है — काम पूरा होते ही मैं यहाँ आवाज़ से बता दूँगा!");
        } catch (Exception e) {
            return err("JarvisOS Coder Link error: " + e.getMessage());
        }
    }

    private JSONObject handleUniversalScreenTask(String rawApp, String rawGoal) {
        try {
            String app = rawApp == null ? "" : rawApp.trim();
            String goal = rawGoal == null ? "" : rawGoal.trim();
            if (goal.isEmpty()) return err("यूनिवर्सल ऑटोमेशन का लक्ष्य (goal) खाली है।");
            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
            if (acc == null) {
                return err("ऑटोमेशन के लिए Accessibility → Jarvis UI & Screen Control चालू करें।");
            }
            int delayMs = 350;
            if (!app.isEmpty() && !app.equalsIgnoreCase("current") && !app.equalsIgnoreCase("screen")) {
                String activePkg = acc.readScreen(4).optString("packageName", "").toLowerCase(Locale.US);
                String aLow = app.toLowerCase(Locale.US).replaceAll("\\s+", "");
                boolean alreadyOpen = !activePkg.isEmpty() && activePkg.replace(".", "").contains(aLow);
                if (!alreadyOpen) {
                    JSONObject lr = launchAppByTarget(app);
                    if (!lr.optBoolean("success", false)) {
                        return err("\"" + app + "\" ऐप नहीं मिला — कृपया पहले स्क्रीन खोलें या सही नाम बोलें।");
                    }
                    delayMs = 950;
                }
            }
            if (gameAgent == null) return err("Universal screen engine uninitialized");
            return gameAgent.startUniversalTask(app, goal, delayMs);
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    public static String answerIncomingPhoneCallNow() {
        return instance != null ? instance.answerPhoneCallWithSpeaker() : "Jarvis सर्विस चालू नहीं है";
    }

    public String joinActivePhoneCall() {
        inCarrierCall = true;
        callAutoJoined = true;
        callAssistDismissedByUser = false;
        userSpeakerOverrideOff = false;
        speakerActive = true;
        scheduleCallSpeakerEnforcement();
        boostCallLoudspeakerVolumes();
        mainHandler.postDelayed(() -> startLiveCall(true), 450);
        return "Haan bhai, call par aa gaya hoon — speaker ON hai!";
    }

    public String answerPhoneCallWithSpeaker() {
        try {
            boolean accepted = false;
            if (Build.VERSION.SDK_INT >= 26 && checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                TelecomManager tm = (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
                if (tm != null) {
                    tm.acceptRingingCall();
                    accepted = true;
                }
            }
            if (!accepted) {
                JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                if (acc != null) {
                    for (String lbl : new String[]{"Answer", "Accept", "जवाब", "स्वीकार", "उठाएँ"}) {
                        JSONObject tap = acc.performAction(new JSONObject().put("action", "tap").put("text", lbl));
                        if (tap.optBoolean("success", false)) {
                            accepted = true;
                            break;
                        }
                    }
                }
            }
            carrierRinging = false;
            callAutoJoined = true;
            callAssistDismissedByUser = false;
            userSpeakerOverrideOff = false;
            speakerActive = true;
            inCarrierCall = true;
            scheduleCallSpeakerEnforcement();
            boostCallLoudspeakerVolumes();
            mainHandler.postDelayed(() -> startLiveCall(true), 950);
            return accepted
                    ? "कॉल रिसीव करके स्पीकरफोन कॉल असिस्टेंट चालू कर दिया है।"
                    : "स्पीकरफोन कॉल असिस्टेंट चालू कर दिया है — बोलकर बात करें।";
        } catch (Exception e) {
            return "कॉल उठाने के लिए Phone परमिशन चालू करें: " + e.getMessage();
        }
    }

    private void setReactorState(ArcReactorView.State state) {
        currentReactorState = state;
        if (overlayHud != null) overlayHud.setReactorState(state);
        for (UiListener l : uiListeners) mainHandler.post(() -> l.onReactorStateChanged(state));
    }

    private void startForegroundSafe(boolean includeMic) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent speakIntent = new Intent(this, JarvisForegroundService.class);
        speakIntent.setAction(ACTION_ASSISTANT_TRIGGER);
        PendingIntent piSpeak = PendingIntent.getService(this, 11, speakIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent stopIntent = new Intent(this, JarvisForegroundService.class);
        stopIntent.setAction(ACTION_SHUTDOWN_JARVIS);
        PendingIntent piStop = PendingIntent.getService(this, 12, stopIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification notif = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("J.A.R.V.I.S. Active")
                .setContentText(liveCallActive ? "Live Hindi Call सक्रिय है" : "Floating HUD, Voice & Termux लिंक सक्रिय")
                .setSmallIcon(R.drawable.ic_studio)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(null, "🎙️ Speak", piSpeak).build())
                .addAction(new Notification.Action.Builder(null, "⏹ Band Karein", piStop).build())
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= 30) {
            boolean hasMic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
            boolean hasCam = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            if (includeMic && hasMic) fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if (mediaProjectionActive) fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            if (cameraVideoActive && hasCam && Build.VERSION.SDK_INT >= 34) fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            try {
                startForeground(NOTIF_ID, notif, fgsType);
            } catch (SecurityException se) {
                int safeType = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
                if (mediaProjectionActive) safeType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
                try {
                    startForeground(NOTIF_ID, notif, safeType);
                } catch (SecurityException ignored) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
                }
            }
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, notif);
        }
    }

    private void createNotificationChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "Jarvis Neural Link", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel(BANK_CHANNEL_ID, "Jarvis Bank Safe Mode", NotificationManager.IMPORTANCE_HIGH));
        }
    }

    private void enterBankSafeMode(String reasonPkg, boolean fromAutoShield) {
        if (gameAgent != null) {
            try { gameAgent.stop("Bank Safe Mode सक्रिय"); } catch (Exception ignored) {}
        }
        stopScreenStreamAndDropFgs();
        stopActiveGeminiLive();
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
        }
        prefs.setBankSafePaused(true);
        lastBankPkg = reasonPkg == null ? "" : reasonPkg;
        bankEnteredAtMs = System.currentTimeMillis();
        bankExitMissingStreak = 0;
        bankRestoreOpenedThisCycle = false;
        voiceSessionVisible = false;
        if (wakeWordManager != null && wakeWordManager.isWakeEnabled()) {
            micPausedByBankMode = true;
            try { wakeWordManager.setWakeWordEnabled(false); } catch (Exception ignored) {}
        }
        try { startForegroundSafe(false); } catch (Exception ignored) {}
        if (overlayHud != null) overlayHud.hideTemporarilyForBankBlocking(800L);
        boolean shouldDisableAcc = prefs == null || prefs.isBankShieldDisableAccessibility();
        boolean disabledAcc = shouldDisableAcc && JarvisAccessibilityService.disableForBankMode();
        mainHandler.removeCallbacks(bankExitWatcherRunnable);
        mainHandler.postDelayed(bankExitWatcherRunnable, 2800L);
        String label = formatBankLabel(reasonPkg);
        java.util.List<String> otherAcc = JarvisAccessibilityService.getOtherEnabledAccessibilityServiceLabels(this);
        postBankSafeNotification(label, otherAcc);
        final String toastTxt;
        if (!otherAcc.isEmpty()) {
            toastTxt = "⚠️ Jarvis बंद है पर अन्य Accessibility चालू है (" + String.join(", ", otherAcc) + ") — Paytm इन्हें भी ब्लॉक कर सकता है!";
        } else if (!shouldDisableAcc) {
            toastTxt = "🛡️ " + label + " Overlay-Only Shield: HUD व Mic पॉज़ (Accessibility चालू रखी गई है)।";
        } else if (fromAutoShield) {
            toastTxt = "🏦 " + label + " सुरक्षित मोड: Overlay, Mic व Accessibility बंद — बाहर आते ही ऑटो-Restore चलेगा!";
        } else {
            toastTxt = "🏦 Bank Safe Mode ON" + (disabledAcc ? " (Accessibility + Overlay + Mic पॉज़)" : " (Overlay + Mic पॉज़)");
        }
        mainHandler.post(() -> Toast.makeText(JarvisForegroundService.this, toastTxt, Toast.LENGTH_LONG).show());
    }

    private void waitForCleanBankEnvironment() {
        for (int i = 0; i < 15; i++) {
            boolean accStillOn = JarvisAccessibilityService.isSystemAccessibilityActive(this);
            boolean overlayStillOn = overlayHud != null && overlayHud.isAnyOverlayAttached();
            boolean castStillOn = isScreenStreamActive();
            if (!accStillOn && !overlayStillOn && !castStillOn) break;
            try { Thread.sleep(100); } catch (InterruptedException ignored) { break; }
        }
        try { Thread.sleep(240); } catch (InterruptedException ignored) {}
    }

    private String resolveBankPackageAlias(String rawTarget) {
        String raw = rawTarget == null ? "" : rawTarget.trim();
        String low = raw.toLowerCase(Locale.US);
        if (low.contains("paytm money") || "paytmmoney".equals(low)) return "com.paytmmoney";
        if (low.contains("paytm business") || low.contains("paytm merchant")) return "com.paytm.merchants";
        if ("paytm".equals(low) || low.contains("paytm")) return raw.contains(".") ? raw : "net.one97.paytm";
        if ("gpay".equals(low) || low.contains("google pay")) return "com.google.android.apps.nbu.paisa.user";
        if ("phonepe".equals(low) || low.contains("phone pe")) return "com.phonepe.app";
        if ("bhim".equals(low) || "upi".equals(low)) return "in.org.npci.upiapp";
        if ("cred".equals(low)) return "com.dreamplug.androidapp";
        return raw;
    }

    private void launchBankAppSafely(String targetPkgOrName) {
        final String raw = resolveBankPackageAlias(targetPkgOrName);
        if (raw.isEmpty()) return;
        rpcExecutor.execute(() -> {
            enterBankSafeMode(raw, false);
            waitForCleanBankEnvironment();
            final java.util.List<String> otherAcc = JarvisAccessibilityService.getOtherEnabledAccessibilityServiceLabels(JarvisForegroundService.this);
            mainHandler.post(() -> {
                try {
                    JSONObject lr = launchAppByTarget(raw, true);
                    if (!lr.optBoolean("success", false)) {
                        Toast.makeText(JarvisForegroundService.this, "ऐप नहीं मिला: " + raw, Toast.LENGTH_SHORT).show();
                    } else if (!otherAcc.isEmpty()) {
                        Toast.makeText(JarvisForegroundService.this,
                                "⚠️ अन्य Accessibility भी ON है (" + String.join(", ", otherAcc) + ") — ब्लॉक दिखे तो Settings से बंद करें।",
                                Toast.LENGTH_LONG).show();
                    }
                } catch (Exception e) {
                    Toast.makeText(JarvisForegroundService.this, "खोलने में दिक्कत: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void launchBankAppWhileOff(String targetPkgOrName) {
        final String raw = resolveBankPackageAlias(targetPkgOrName);
        if (overlayHud != null) overlayHud.hideTemporarilyForBank();
        JarvisAccessibilityService.disableForBankMode();
        rpcExecutor.execute(() -> {
            waitForCleanBankEnvironment();
            mainHandler.post(() -> {
                try {
                    if (!raw.isEmpty()) {
                        JSONObject lr = launchAppByTarget(raw, true);
                        if (!lr.optBoolean("success", false)) {
                            Toast.makeText(JarvisForegroundService.this, "ऐप नहीं मिला: " + raw, Toast.LENGTH_SHORT).show();
                        }
                    }
                } catch (Exception ignored) {}
                shutdownJarvisCompletely();
            });
        });
    }

    private void shutdownAndLaunchBankApp(String targetPkgOrName) {
        final String raw = resolveBankPackageAlias(targetPkgOrName);
        if (gameAgent != null) {
            try { gameAgent.stop("Full Bank Safe Shutdown"); } catch (Exception ignored) {}
        }
        stopScreenStreamAndDropFgs();
        stopActiveGeminiLive();
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
        }
        if (wakeWordManager != null) {
            try { wakeWordManager.destroy(); } catch (Exception ignored) {}
        }
        if (overlayHud != null) overlayHud.hideTemporarilyForBankBlocking(800L);
        JarvisAccessibilityService.disableForBankMode();
        rpcExecutor.execute(() -> {
            waitForCleanBankEnvironment();
            final java.util.List<String> otherAcc = JarvisAccessibilityService.getOtherEnabledAccessibilityServiceLabels(JarvisForegroundService.this);
            mainHandler.post(() -> {
                shutdownJarvisCompletely();
                try {
                    if (!raw.isEmpty()) {
                        JSONObject lr = launchAppByTarget(raw, true);
                        if (!lr.optBoolean("success", false)) {
                            Toast.makeText(getApplicationContext(), "ऐप नहीं मिला: " + raw, Toast.LENGTH_SHORT).show();
                            return;
                        }
                    }
                    String msg = otherAcc.isEmpty()
                            ? "💣 Jarvis 100% बंद — Paytm बिल्कुल साफ़ मोड में खुला! पेमेंट के बाद Jarvis ऐप से ON करें।"
                            : ("⚠️ Jarvis 100% बंद है, पर अन्य Accessibility ON है: " + String.join(", ", otherAcc));
                    Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(getApplicationContext(), "खोलने में दिक्कत: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void exitBankSafeMode(boolean promptAccessibilityIfOff) {
        mainHandler.removeCallbacks(bankExitWatcherRunnable);
        prefs.setBankSafePaused(false);
        bankExitMissingStreak = 0;
        cancelBankSafeNotification();
        if (overlayHud != null) overlayHud.clearBankSuppressionAndShowOrb();
        if (micPausedByBankMode || prefs.isWakeWordEnabled()) {
            micPausedByBankMode = false;
            if (prefs.isWakeWordEnabled() && wakeWordManager != null) {
                try { wakeWordManager.setWakeWordEnabled(true); } catch (Exception ignored) {}
            }
            try { startForegroundSafe(prefs.isWakeWordEnabled() || liveCallActive); } catch (Exception ignored) {}
        }
        boolean accActive = JarvisAccessibilityService.isSystemAccessibilityActive(this);
        if (!accActive) {
            boolean silentlyRestored = trySilentRestoreAccessibility();
            if (silentlyRestored) {
                OAuthManager.notifyAuthChanged(this);
                mainHandler.post(() -> Toast.makeText(JarvisForegroundService.this,
                        "✅ Paytm बंद — Jarvis Accessibility, HUD व Mic अपने-आप ON हो गए!", Toast.LENGTH_LONG).show());
                return;
            }
            if (promptAccessibilityIfOff) {
                boolean wantAutoPrompt = prefs == null || prefs.isAutoRestoreAccOnBankExit();
                if (wantAutoPrompt && !bankRestoreOpenedThisCycle) {
                    bankRestoreOpenedThisCycle = true;
                    openAccessibilitySettingsFocused(this);
                    mainHandler.post(() -> Toast.makeText(JarvisForegroundService.this,
                            "⚡ Paytm बंद — बस 1 टैप में Jarvis Accessibility ON कर दें!", Toast.LENGTH_LONG).show());
                } else {
                    mainHandler.post(() -> Toast.makeText(JarvisForegroundService.this,
                            "⚡ Floating HUD व Mic वापस आ गए! टैप/गेम के लिए Accessibility ऑन कर लें।", Toast.LENGTH_LONG).show());
                }
            }
        }
        OAuthManager.notifyAuthChanged(this);
    }

    public static boolean hasUsageStatsPermission(Context ctx) {
        if (ctx == null) return false;
        try {
            AppOpsManager aom = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (aom == null) return false;
            int mode = Build.VERSION.SDK_INT >= 29
                    ? aom.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.getPackageName())
                    : aom.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), ctx.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean hasWriteSecureSettingsPermission(Context ctx) {
        if (ctx == null) return false;
        try {
            return ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void openAccessibilitySettingsFocused(Context ctx) {
        if (ctx == null) return;
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String svcComponent = new ComponentName(ctx.getPackageName(), JarvisAccessibilityService.class.getName()).flattenToString();
            android.os.Bundle bundle = new android.os.Bundle();
            bundle.putString(":settings:fragment_args_key", svcComponent);
            i.putExtra(":settings:fragment_args_key", svcComponent);
            i.putExtra(":settings:show_fragment_args", bundle);
            ctx.startActivity(i);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
            } catch (Exception ignored) {}
        }
    }

    private boolean trySilentRestoreAccessibility() {
        return trySilentRestoreAccessibility(this);
    }

    public static boolean trySilentRestoreAccessibility(Context ctx) {
        if (ctx == null || !hasWriteSecureSettingsPermission(ctx)) return false;
        try {
            String target = new ComponentName(ctx.getPackageName(), JarvisAccessibilityService.class.getName()).flattenToString();
            String existing = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String next;
            if (existing == null || existing.trim().isEmpty()) {
                next = target;
            } else {
                boolean has = false;
                for (String item : existing.split(":")) {
                    if (target.equalsIgnoreCase(item.trim())) {
                        has = true;
                        break;
                    }
                }
                next = has ? existing : (existing + ":" + target);
            }
            boolean w1 = Settings.Secure.putString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next);
            boolean w2 = Settings.Secure.putInt(ctx.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            return w1 && w2;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean tryAutoRestoreAccessibilityFromResume(Context ctx) {
        if (ctx == null) return false;
        StudioPrefs p = new StudioPrefs(ctx);
        if (p.isBankSafePaused() || !p.isKeepAccessibilityAutoOn() || !p.isAutoRestoreAccOnBankExit()) {
            return false;
        }
        if (JarvisAccessibilityService.isSystemAccessibilityActive(ctx)) return false;
        boolean restored = trySilentRestoreAccessibility(ctx);
        if (restored) OAuthManager.notifyAuthChanged(ctx);
        return restored;
    }

    private String detectForegroundPackageCompat() {
        try {
            if (hasUsageStatsPermission(this)) {
                UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
                if (usm != null) {
                    long end = System.currentTimeMillis();
                    long begin = end - 300_000L;
                    UsageEvents events = usm.queryEvents(begin, end);
                    UsageEvents.Event ev = new UsageEvents.Event();
                    String lastPkg = "";
                    long lastTs = 0L;
                    while (events.hasNextEvent()) {
                        events.getNextEvent(ev);
                        if (ev.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED && ev.getTimeStamp() >= lastTs) {
                            lastTs = ev.getTimeStamp();
                            lastPkg = ev.getPackageName();
                        }
                    }
                    if (lastPkg != null && !lastPkg.isEmpty()) return lastPkg;

                    List<UsageStats> stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, end - 300_000L, end);
                    if (stats != null) {
                        UsageStats recent = null;
                        for (UsageStats s : stats) {
                            if (recent == null || s.getLastTimeUsed() > recent.getLastTimeUsed()) recent = s;
                        }
                        if (recent != null && recent.getPackageName() != null) return recent.getPackageName();
                    }
                }
            }
            if (MainActivity.isForegrounded() || (MiniBrowserActivity.activeInstance != null && MiniBrowserActivity.activeInstance.hasWindowFocus())) {
                return getPackageName();
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private String formatBankLabel(String pkg) {
        if (pkg == null || pkg.isEmpty() || "manual".equals(pkg)) return "Bank / UPI";
        String low = pkg.toLowerCase(Locale.US);
        if (low.contains("paytm")) return "Paytm";
        if (low.contains("phonepe")) return "PhonePe";
        if (low.contains("nbu.paisa")) return "Google Pay";
        if (low.contains("npci")) return "BHIM UPI";
        if (low.contains("sbi")) return "SBI YONO";
        if (low.contains("hdfc")) return "HDFC";
        if (low.contains("icici")) return "ICICI";
        if (low.contains("kotak")) return "Kotak";
        if (low.contains("axis")) return "Axis";
        if (low.contains("dreamplug")) return "CRED";
        return pkg;
    }

    private void postBankSafeNotification(String bankLabel, java.util.List<String> otherAcc) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;

            Intent restoreOrb = new Intent(this, JarvisForegroundService.class);
            restoreOrb.setAction(ACTION_RESTORE_OVERLAY_FROM_BANK);
            PendingIntent piOrb = PendingIntent.getService(this, 21, restoreOrb,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            Intent openAcc = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            openAcc.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String svcComponent = new ComponentName(getPackageName(), JarvisAccessibilityService.class.getName()).flattenToString();
            android.os.Bundle bundle = new android.os.Bundle();
            bundle.putString(":settings:fragment_args_key", svcComponent);
            openAcc.putExtra(":settings:fragment_args_key", svcComponent);
            openAcc.putExtra(":settings:show_fragment_args", bundle);
            PendingIntent piAcc = PendingIntent.getActivity(this, 22, openAcc,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

            String bodyText = (otherAcc != null && !otherAcc.isEmpty())
                    ? ("अन्य Accessibility भी चालू है: " + String.join(", ", otherAcc) + " — पेमेंट के बाद Restore करें।")
                    : "Paytm/UPI के लिए Overlay, Mic व Accessibility पॉज़ हैं। पेमेंट के बाद Restore करें।";

            Notification n = new Notification.Builder(this, BANK_CHANNEL_ID)
                    .setContentTitle("🏦 Bank Safe Mode ON (" + bankLabel + ")")
                    .setContentText(bodyText)
                    .setStyle(new Notification.BigTextStyle().bigText(bodyText))
                    .setSmallIcon(R.drawable.ic_studio)
                    .setContentIntent(piOrb)
                    .addAction(new Notification.Action.Builder(null, "⚡ Floating HUD", piOrb).build())
                    .addAction(new Notification.Action.Builder(null, "🔓 Accessibility ON", piAcc).build())
                    .setAutoCancel(true)
                    .build();
            nm.notify(BANK_NOTIF_ID, n);
        } catch (Exception ignored) {}
    }

    private void cancelBankSafeNotification() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(BANK_NOTIF_ID);
        } catch (Exception ignored) {}
    }

    private void postAccRestoreNotification() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
            Intent openAcc = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            openAcc.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String svcComponent = new ComponentName(getPackageName(), JarvisAccessibilityService.class.getName()).flattenToString();
            android.os.Bundle bundle = new android.os.Bundle();
            bundle.putString(":settings:fragment_args_key", svcComponent);
            openAcc.putExtra(":settings:fragment_args_key", svcComponent);
            openAcc.putExtra(":settings:show_fragment_args", bundle);
            PendingIntent piAcc = PendingIntent.getActivity(this, 23, openAcc,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(this, BANK_CHANNEL_ID)
                    .setContentTitle("🔓 Jarvis Accessibility बंद हो गई")
                    .setContentText("टैप/ऐप ऑटोमेशन के लिए 1 टैप में Accessibility वापस ON करें।")
                    .setSmallIcon(R.drawable.ic_studio)
                    .setContentIntent(piAcc)
                    .addAction(new Notification.Action.Builder(null, "⚡ Enable Now", piAcc).build())
                    .setAutoCancel(true)
                    .build();
            nm.notify(ACC_RESTORE_NOTIF_ID, n);
        } catch (Exception ignored) {}
    }

    private void cancelAccRestoreNotification() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(ACC_RESTORE_NOTIF_ID);
        } catch (Exception ignored) {}
    }

    private void registerDeviceWithServer() {
        rpcExecutor.execute(() -> {
            try {
                syncGeminiKeyToTermuxBlocking();
                pullCoreMemoryBlocking();
                JSONObject reg = new JSONObject();
                reg.put("type", "device_register");
                reg.put("accessibilityEnabled", JarvisAccessibilityService.isServiceEnabled());
                reg.put("notificationListenerEnabled", JarvisNotificationService.isServiceEnabled());
                JSONObject info = new JSONObject();
                info.put("manufacturer", Build.MANUFACTURER);
                info.put("model", Build.MODEL);
                info.put("sdkInt", Build.VERSION.SDK_INT);
                reg.put("deviceInfo", info);
                reg.put("installedApps", queryInstalledApps(""));
                bridgeClient.sendText(reg.toString());
            } catch (Exception ignored) {}
        });
    }

    private void syncGeminiKeyToTermuxAsync() {
        rpcExecutor.execute(this::syncGeminiKeyToTermuxBlocking);
    }

    private void pullCoreMemoryBlocking() {
        if (prefs == null) return;
        try {
            HttpJson.Resp mr = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/open-door/memory", null,
                    new JSONObject().put("action", "recall").put("query", "").toString(), 3500);
            if (mr != null && mr.ok && mr.body != null) {
                JSONObject obj = new JSONObject(mr.body);
                if (obj.optBoolean("success", false)) {
                    prefs.mergeCoreMemoryFacts(
                            obj.optJSONArray("facts"),
                            obj.optJSONObject("notes"),
                            obj.optJSONObject("preferences"));
                }
            }
        } catch (Exception ignored) {}
    }

    private void syncGeminiKeyToTermuxBlocking() {
        String key = prefs != null ? prefs.getGeminiKey().trim() : "";
        if (key.isEmpty()) return;
        String model = prefs.getGeminiModel();
        String sig = key + "|" + model;
        if (sig.equals(lastSyncedGeminiSig)) return;
        try {
            JSONObject gem = new JSONObject()
                    .put("apiKey", key)
                    .put("model", model);
            JSONObject payload = new JSONObject()
                    .put("activeProvider", "gemini")
                    .put("providers", new JSONObject().put("gemini", gem));
            HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/settings", null, payload.toString(), 3000);
            if (r != null && r.ok) {
                lastSyncedGeminiSig = sig;
            }
        } catch (Exception ignored) {}
    }

    public static void speakFromBrowser(String text) {
        JarvisForegroundService svc = instance;
        if (svc == null || text == null || text.trim().isEmpty()) return;
        svc.speakHindiOrEn(cleanSpeechText(text, 800), "jarvis_browser_tts", TextToSpeech.QUEUE_FLUSH);
    }

    public static String saveExtractedApiKey(Context ctx, String provider, String url, String apiKey) {
        if (ctx == null || apiKey == null || apiKey.trim().isEmpty()) {
            return "API Key खाली है।";
        }
        String k = apiKey.trim();
        String p = (provider == null || provider.trim().isEmpty())
                ? MiniBrowserActivity.guessProviderFromUrlOrText("", url, k)
                : provider.trim().toLowerCase(Locale.US);
        StudioPrefs prefs = new StudioPrefs(ctx);
        prefs.saveExtractedProviderKey(p, k);

        if ("gemini".equals(p)) {
            prefs.addJarvisAccount("Auto Browser", k);
        } else if ("elevenlabs".equals(p)) {
            prefs.setElevenLabsKey(k);
        } else if ("openai".equals(p)) {
            prefs.setOpenAiTtsKey(k);
        } else if ("github".equals(p)) {
            prefs.setGithubToken(k);
        } else if ("vercel".equals(p)) {
            prefs.setVercelToken(k);
        } else if ("pexels".equals(p)) {
            prefs.setPexelsKey(k);
        } else if ("pixabay".equals(p)) {
            prefs.setPixabayKey(k);
        } else if ("klipy".equals(p)) {
            prefs.setKlipyKey(k);
        } else if ("giphy".equals(p)) {
            prefs.setGiphyKey(k);
        } else if ("replicate".equals(p)) {
            prefs.setReplicateKey(k);
        } else if ("fal".equals(p)) {
            prefs.setFalKey(k);
        } else if ("pollinations".equals(p)) {
            prefs.setPollinationsKey(k);
        } else if ("wireflow".equals(p) || "wavespeed".equals(p) || "minimax".equals(p)
                || "302ai".equals(p) || "piapi".equals(p) || "eachlabs".equals(p)
                || "kie".equals(p) || "luma".equals(p)) {
            prefs.setNamedVideoKey(p, k);
        } else if ("huggingface".equals(p)) {
            prefs.setHfVideoToken(k);
        }

        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(p + " API Key", k));
        } catch (Exception ignored) {}

        // Also sync asynchronously to jarvis-core (Termux) so cloud/LLM router gets it right away
        new Thread(() -> {
            try {
                String baseUrl = prefs.getTermuxHttpUrl();
                if ("github".equals(p) || "vercel".equals(p)) {
                    JSONObject tokBody = new JSONObject();
                    if ("github".equals(p)) tokBody.put("githubToken", k);
                    else tokBody.put("vercelToken", k);
                    HttpJson.postJson(baseUrl + "/api/deploy/tokens", null, tokBody.toString(), 6000);
                } else if ("gemini".equals(p) || "groq".equals(p) || "openrouter".equals(p) || "cerebras".equals(p)
                        || "nvidia".equals(p) || "mistral".equals(p) || "huggingface".equals(p)
                        || "deepseek".equals(p) || "openai".equals(p) || "together".equals(p)) {
                    JSONObject body = new JSONObject().put("providers",
                            new JSONObject().put(p, new JSONObject().put("apiKey", k)));
                    HttpJson.postJson(baseUrl + "/api/settings", null, body.toString(), 6000);
                }
            } catch (Exception ignored) {}
        }, "SyncExtractedKey").start();

        OAuthManager.notifyAuthChanged(ctx);
        if (instance != null) instance.syncGeminiKeyToTermuxAsync();
        return "✅ " + p.toUpperCase(Locale.US) + " की API Key निकलकर Jarvis व Termux में सेव हो गई!";
    }

    public JSONObject handleExtractApiFromBrowser(JSONObject args) {
        JSONObject out = new JSONObject();
        try {
            String provider = args != null ? args.optString("provider", "").trim() : "";
            String url = args != null ? args.optString("url", "").trim() : "";
            boolean saveKey = args == null || args.optBoolean("save_key", true);

            // 1. If MiniBrowserActivity is ALREADY open and user asked "iski api nikal" without changing target
            if (provider.isEmpty() && url.isEmpty() && MiniBrowserActivity.triggerExtractOnActiveBrowser(this, "", saveKey)) {
                return out.put("success", true).put("message", "🔑 खुले हुए Jarvis ब्राउज़र पेज से API Key निकाल रहा हूँ...");
            }

            // 2. If Chrome/another app is visible, first check if an unmasked API key is ALREADY visible on screen!
            if (provider.isEmpty() && url.isEmpty()) {
                JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                if (acc != null) {
                    JSONObject scr = acc.readScreen(20);
                    String txt = scr.optString("summary", "") + "\n" + scr.optString("screen", "");
                    String pkg = scr.optString("packageName", "");
                    String visibleKey = MiniBrowserActivity.findValidKeyInText(txt);
                    if (!visibleKey.isEmpty()) {
                        String msg = saveExtractedApiKey(this, "", txt, visibleKey);
                        return out.put("success", true).put("extracted", true).put("message", msg);
                    }
                    String guessedProv = MiniBrowserActivity.guessProviderFromUrlOrText("", pkg + " " + txt, "");
                    if (!"custom".equals(guessedProv)) {
                        provider = guessedProv;
                    }
                }
            }

            String targetUrl = !url.isEmpty()
                    ? MiniBrowserActivity.resolveApiPortalUrl(url)
                    : MiniBrowserActivity.resolveApiPortalUrl(provider);
            if (targetUrl.isEmpty()) {
                // Default to MiniBrowser active tab if open, else AI Studio keys portal
                if (MiniBrowserActivity.triggerExtractOnActiveBrowser(this, provider, saveKey)) {
                    return out.put("success", true).put("message", "🔑 खुले पेज पर API Key स्कैन शुरू कर दिया है।");
                }
                targetUrl = "https://aistudio.google.com/app/apikey";
                if (provider.isEmpty()) provider = "gemini";
            }

            Intent mb = new Intent(this, MiniBrowserActivity.class);
            mb.putExtra(MiniBrowserActivity.EXTRA_URL, targetUrl);
            mb.putExtra(MiniBrowserActivity.EXTRA_EXTRACT_API_AUTO, true);
            mb.putExtra(MiniBrowserActivity.EXTRA_EXTRACT_API_PROVIDER, provider);
            mb.putExtra(MiniBrowserActivity.EXTRA_SAVE_EXTRACTED_KEY, saveKey);
            mb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(mb);

            String label = provider.isEmpty() ? targetUrl : provider.toUpperCase(Locale.US);
            return out.put("success", true).put("url", targetUrl)
                    .put("message", "🌐 Browser में " + label + " API पेज खोलकर ऑटो-एक्सट्रैक्ट शुरू कर दिया है!");
        } catch (Exception e) {
            return err("Browser API Extractor त्रुटि: " + e.getMessage());
        }
    }

    public String openAppSearchOrUrl(String app, String query) {
        try {
            Intent intent;
            String q = query == null ? "" : query.trim();
            if ("browser".equals(app) || "mini_browser".equals(app) || "url".equals(app) || "google".equals(app) || "duckduckgo".equals(app) || "ddg".equals(app)) {
                String targetUrl;
                if (q.isEmpty()) {
                    targetUrl = "https://duckduckgo.com";
                } else if (q.startsWith("http://") || q.startsWith("https://")) {
                    targetUrl = q;
                } else if (!q.contains(" ") && q.contains(".")) {
                    targetUrl = "https://" + q;
                } else {
                    targetUrl = "https://duckduckgo.com/?q=" + Uri.encode(q);
                }
                Intent mb = new Intent(this, MiniBrowserActivity.class);
                mb.putExtra(MiniBrowserActivity.EXTRA_URL, targetUrl);
                mb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(mb);
                return "🌐 Jarvis Mini Browser में \"" + (q.isEmpty() ? "DuckDuckGo" : q) + "\" खोल दिया है।";
            }
            if ("youtube".equals(app)) {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)));
                intent.setPackage("com.google.android.youtube");
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(intent);
                    return "YouTube में \"" + q + "\" सर्च खोल दिया।";
                } catch (Exception ignored) {
                    intent.setPackage(null);
                    startActivity(intent);
                    return "ब्राउज़र में YouTube सर्च खोल दिया।";
                }
            } else if ("maps".equals(app)) {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q)));
            } else if ("playstore".equals(app)) {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(q) + "&c=apps"));
            } else {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(q)));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            return app + " में \"" + q + "\" खोल दिया।";
        } catch (Exception e) {
            return "खोलने में दिक्कत आई: " + e.getMessage();
        }
    }

    public JSONObject performSmartWebSearch(String query) {
        JSONObject out = new JSONObject();
        try {
            if (query == null || query.trim().isEmpty()) return err("Search query empty");
            // 1. Direct In-APK DuckDuckGo HTML Lite search (works fast even without jarvis-core 8080!)
            try {
                java.util.Map<String, String> hdr = new java.util.HashMap<>();
                hdr.put("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36");
                hdr.put("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8");
                HttpJson.Resp hRes = HttpJson.get("https://html.duckduckgo.com/html/?q=" + Uri.encode(query), hdr, 7000);
                if (hRes.ok && hRes.body != null) {
                    java.util.regex.Matcher sm = Pattern.compile("<a[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>", Pattern.CASE_INSENSITIVE).matcher(hRes.body);
                    JSONArray resArr = new JSONArray();
                    StringBuilder sb = new StringBuilder();
                    int cnt = 0;
                    while (sm.find() && cnt < 4) {
                        String rawHref = sm.group(1);
                        String snip = sm.group(2).replaceAll("<[^>]+>", " ").replaceAll("&amp;", "&").replaceAll("&quot;", "\"").replaceAll("&#39;", "'").replaceAll("\\s+", " ").trim();
                        String cleanUrl = rawHref;
                        java.util.regex.Matcher um = Pattern.compile("uddg=([^&]+)").matcher(rawHref);
                        if (um.find()) cleanUrl = Uri.decode(um.group(1));
                        else if (rawHref.startsWith("//")) cleanUrl = "https:" + rawHref;
                        if (!snip.isEmpty()) {
                            resArr.put(new JSONObject().put("snippet", snip).put("url", cleanUrl));
                            if (cnt < 3) sb.append(snip).append(" ");
                            cnt++;
                        }
                    }
                    if (resArr.length() > 0) {
                        out.put("success", true).put("engine", "duckduckgo").put("query", query)
                           .put("results", resArr).put("summary", sb.toString().trim());
                        return out;
                    }
                }
            } catch (Exception ignored) {}

            // 2. Fallback: Termux jarvis-core webSearch (DuckDuckGo HTML + Instant Answer)
            try {
                HttpJson.Resp tr = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/web/search?q=" + Uri.encode(query) + "&max=4", null, 6000);
                if (tr.ok && tr.body != null) {
                    JSONObject tj = new JSONObject(tr.body);
                    JSONArray arr = tj.optJSONArray("results");
                    if (arr != null && arr.length() > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < Math.min(3, arr.length()); i++) {
                            String sn = arr.getJSONObject(i).optString("snippet", "").trim();
                            if (!sn.isEmpty()) sb.append(sn).append(" ");
                        }
                        if (sb.length() > 0) {
                            out.put("success", true).put("engine", "duckduckgo").put("query", query).put("results", arr).put("summary", sb.toString().trim());
                            return out;
                        }
                    }
                }
            } catch (Exception ignored) {}

            // 3. Direct Android DuckDuckGo Instant Answer API
            String ddgUrl = "https://api.duckduckgo.com/?q=" + Uri.encode(query) + "&format=json&no_html=1&skip_disambig=1";
            HttpJson.Resp dr = HttpJson.get(ddgUrl, null, 7000);
            if (dr.ok && dr.body != null) {
                JSONObject dj = new JSONObject(dr.body);
                String abs = dj.optString("AbstractText", "").trim();
                if (!abs.isEmpty()) {
                    out.put("success", true).put("engine", "duckduckgo").put("query", query).put("summary", abs).put("url", dj.optString("AbstractURL", ""));
                    return out;
                }
                JSONArray rel = dj.optJSONArray("RelatedTopics");
                if (rel != null && rel.length() > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < Math.min(3, rel.length()); i++) {
                        String t = rel.optJSONObject(i) != null ? rel.optJSONObject(i).optString("Text", "").trim() : "";
                        if (!t.isEmpty()) sb.append(t).append(" ");
                    }
                    if (sb.length() > 0) {
                        out.put("success", true).put("engine", "duckduckgo").put("query", query).put("summary", sb.toString().trim());
                        return out;
                    }
                }
            }

            // 4. Wikipedia Search Summary fallback
            String wikiApi = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=" + Uri.encode(query) + "&format=json&srlimit=2";
            HttpJson.Resp wr = HttpJson.get(wikiApi, null, 7000);
            if (wr.ok && wr.body != null) {
                JSONArray sr = new JSONObject(wr.body).optJSONObject("query") != null
                        ? new JSONObject(wr.body).optJSONObject("query").optJSONArray("search") : null;
                if (sr != null && sr.length() > 0) {
                    String sn = sr.getJSONObject(0).optString("snippet", "").replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
                    if (!sn.isEmpty()) {
                        out.put("success", true).put("engine", "wikipedia").put("query", query).put("summary", sn);
                        return out;
                    }
                }
            }
            return out.put("success", false).put("engine", "duckduckgo").put("summary", "");
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    public JSONObject handleJarvisAppControl(String action, String target, String value) {
        try {
            String act = action == null ? "open_app" : action.trim().toLowerCase(Locale.US);
            if ("open_browser".equals(act)) {
                return new JSONObject().put("success", true).put("message", openAppSearchOrUrl("browser", value.isEmpty() ? target : value));
            }
            if ("daily_upload_on".equals(act)) {
                prefs.setScheduleEnabled(true);
                DailyScheduler.applySchedule(this, prefs);
                OAuthManager.notifyAuthChanged(this);
                return new JSONObject().put("success", true).put("message", "✅ रोज़ाना Auto3D अपलोड हमेशा के लिए ऑन हो गया!");
            }
            if ("render_3d".equals(act)) {
                Intent ap = new Intent(this, AutoPilotService.class);
                ap.putExtra("auto_upload", false);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(ap); else startService(ap);
                return new JSONObject().put("success", true).put("message", "🎬 CineForge 3D rendering started!");
            }
            if ("switch_account".equals(act)) {
                return switchJarvisAccountNext();
            }
            return MainActivity.dispatchUiControl(this, act, target, value);
        } catch (Exception e) {
            return err("Jarvis App Control error: " + e.getMessage());
        }
    }

    private JSONObject switchJarvisAccountNext() {
        try {
            JSONArray accts = prefs.getJarvisAccounts();
            if (accts == null || accts.length() == 0) {
                return err("कोई बैकअप Jarvis Account सेव नहीं है। Setup में जाकर जोड़ें।");
            }
            int cur = 0;
            for (int i = 0; i < accts.length(); i++) {
                JSONObject o = accts.optJSONObject(i);
                if (o != null && o.optBoolean("active", false)) {
                    cur = i;
                    break;
                }
            }
            int next = (cur + 1) % accts.length();
            JSONObject obj = accts.optJSONObject(next);
            String nextId = obj != null ? obj.optString("id", "") : "";
            JSONObject sw = prefs.switchJarvisAccount(nextId);
            String label = obj != null ? obj.optString("label", "Account " + (next + 1)) : ("Account " + (next + 1));
            if (liveCallActive) mainHandler.post(() -> startLiveCall(lastInPhoneCallMode));
            OAuthManager.notifyAuthChanged(this);
            return new JSONObject()
                .put("success", sw.optBoolean("success", true))
                .put("message", "🔄 Jarvis Account स्विच हो गया: " + label);
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    public JSONObject placeNetVoipCall(String platform, String target, String roomName) {
        JSONObject out = new JSONObject();
        try {
            String plat = platform == null ? "webrtc" : platform.trim().toLowerCase(Locale.US);
            String tgt = target == null ? "" : target.trim();
            if (plat.contains("whatsapp") || plat.contains("wa")) {
                String[] resolved = !tgt.isEmpty() ? resolveContactPhone(tgt) : new String[]{"", ""};
                String num = resolved[0].replaceAll("[^\\d]", "");
                boolean video = plat.contains("video");
                if (!num.isEmpty()) {
                    if (num.length() == 10) num = "91" + num;
                    Intent wa = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + num));
                    wa.setPackage("com.whatsapp");
                    wa.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(wa);
                    Thread.sleep(1600);
                    JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                    if (acc != null) {
                        acc.performAction(new JSONObject().put("action", "tap").put("text", video ? "Video call" : "Voice call"));
                    }
                    return out.put("success", true).put("message", "📞 WhatsApp " + (video ? "Video" : "Voice") + " Net Call शुरू की: " + resolved[1]);
                }
                return handleUniversalScreenTask("WhatsApp",
                        "Search contact '" + tgt + "', open chat, and tap " + (video ? "Video call" : "Voice call") + " icon at top right.");
            }
            if (plat.contains("telegram") || plat.contains("tg")) {
                return handleUniversalScreenTask("Telegram",
                        "Search '" + tgt + "', open chat, open profile top bar and tap Call.");
            }
            if ("sip".equals(plat) && !tgt.isEmpty()) {
                Intent sip = new Intent(Intent.ACTION_VIEW, Uri.parse(tgt.startsWith("sip:") ? tgt : ("sip:" + tgt)));
                sip.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(sip);
                return out.put("success", true).put("message", "📡 SIP Net Call खोली: " + tgt);
            }
            if ("webhook".equals(plat) && !prefs.getVoipWebhookUrl().isEmpty()) {
                String body = new JSONObject().put("target", tgt).put("roomName", roomName).toString();
                HttpJson.Resp r = HttpJson.postJson(prefs.getVoipWebhookUrl(), null, body, 10000);
                return out.put("success", r.ok).put("message", r.ok ? "📞 VoIP Webhook Call भेजी गई!" : ("VoIP Webhook त्रुटि: " + r.error));
            }
            String cleanRoom = (roomName != null && !roomName.trim().isEmpty())
                    ? roomName.trim().replaceAll("[^a-zA-Z0-9_-]+", "-")
                    : ("JarvisCall-" + Long.toString(System.currentTimeMillis() % 1000000, 36));
            String url = "https://meet.jit.si/" + Uri.encode(cleanRoom) + "#config.startWithAudioMuted=false&config.startWithVideoMuted=true";
            try {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Jarvis Net Call Link", url));
            } catch (Exception ignored) {}
            openAppSearchOrUrl("browser", url);
            return out.put("success", true).put("roomUrl", url)
                    .put("message", "🌐 Internet Voice Call रूम Mini Browser में खुल गया है और कॉल लिंक क्लिपबोर्ड पर कॉपी हो गया (" + cleanRoom + ")—बस लिंक जिसे कॉल करना हो उसे भेज दें!");
        } catch (Exception e) {
            return err("Net Call त्रुटि: " + e.getMessage());
        }
    }

    private void syncCoreDeployKeysSync() {
        try {
            if (prefs == null) return;
            HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/deploy/sync-bundle", null, 4000);
            if (r.ok && r.body != null) {
                JSONObject j = new JSONObject(r.body);
                if (!j.optString("githubToken", "").isEmpty()) prefs.setGithubToken(j.optString("githubToken", ""));
                if (!j.optString("vercelToken", "").isEmpty()) prefs.setVercelToken(j.optString("vercelToken", ""));
                if (!j.optString("googleApiKey", "").isEmpty()) prefs.setGoogleCloudApiKey(j.optString("googleApiKey", ""));
                String gPri = j.optString("geminiApiKey", "").trim();
                String gBkp = j.optString("geminiBackupKeys", "").trim();
                java.util.List<String> existingPool = prefs.getGeminiKeyPool();
                if (!gPri.isEmpty() && !existingPool.contains(gPri)) {
                    prefs.addJarvisAccount("Jarvis Pool #1", gPri);
                    existingPool.add(gPri);
                }
                if (!gBkp.isEmpty()) {
                    int idx = existingPool.size() + 1;
                    for (String part : gBkp.split(",")) {
                        String ck = part.trim();
                        if (!ck.isEmpty() && !existingPool.contains(ck)) {
                            prefs.addJarvisAccount("Jarvis Pool #" + idx++, ck);
                            existingPool.add(ck);
                        }
                    }
                }
                String gq = j.optString("groqApiKey", "").trim();
                if (!gq.isEmpty() && AiProviderClient.getProviderConfig(prefs, "groq").optString("apiKey", "").isEmpty()) {
                    AiProviderClient.saveProviderConfig(prefs, "groq", "https://api.groq.com/openai/v1", gq, "llama-3.3-70b-versatile");
                }
                String orKey = j.optString("openrouterApiKey", "").trim();
                if (!orKey.isEmpty() && AiProviderClient.getProviderConfig(prefs, "openrouter").optString("apiKey", "").isEmpty()) {
                    AiProviderClient.saveProviderConfig(prefs, "openrouter", "https://openrouter.ai/api/v1", orKey, "meta-llama/llama-3.3-70b-instruct:free");
                }
            }
            HttpJson.Resp mr = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/open-door/memory", null, 4000);
            if (mr.ok && mr.body != null) {
                JSONObject mj = new JSONObject(mr.body);
                prefs.mergeCoreMemoryFacts(mj.optJSONArray("facts"), mj.optJSONObject("notes"), mj.optJSONObject("preferences"));
            }
            HttpJson.Resp sr = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/skills/learned", null, 4000);
            if (sr.ok && sr.body != null) {
                JSONObject sj = new JSONObject(sr.body);
                JSONArray remoteSkills = sj.optJSONArray("skills");
                if (remoteSkills != null) {
                    for (int i = 0; i < remoteSkills.length(); i++) {
                        JSONObject rs = remoteSkills.optJSONObject(i);
                        if (rs == null) continue;
                        String skId = rs.optString("id", rs.optString("name", "")).trim();
                        if (!skId.isEmpty() && JarvisDynamicSkillEngine.findSkill(this, skId) == null) {
                            JarvisDynamicSkillEngine.addOrUpdateSkill(this, rs);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    public JSONObject handleJarvisMemoryTool(JSONObject args) {
        try {
            if (args == null) args = new JSONObject();
            String action = args.optString("action", "recall").trim().toLowerCase(Locale.US);
            String cat = args.optString("category", "facts").trim();
            String key = args.optString("key", "").trim();
            String fact = args.optString("fact", args.optString("value", args.optString("text", ""))).trim();
            String query = args.optString("query", "").trim();

            if ("save".equals(action) || "add".equals(action)) {
                if (fact.isEmpty() && !query.isEmpty()) fact = query;
                JSONObject res = prefs.saveMemoryEntry(cat, key, fact);
                final String syncCat = cat;
                final String syncKey = key.isEmpty() ? fact : key;
                final String syncVal = fact;
                rpcExecutor.execute(() -> {
                    try {
                        HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/open-door/memory", null,
                                new JSONObject().put("action", "save").put("category", syncCat).put("key", syncKey).put("value", syncVal).toString(), 4000);
                    } catch (Exception ignored) {}
                });
                return res;
            } else if ("forget".equals(action) || "delete".equals(action) || "remove".equals(action)) {
                return prefs.forgetMemoryEntry(!query.isEmpty() ? query : (!fact.isEmpty() ? fact : key));
            } else {
                // recall / list
                try {
                    HttpJson.Resp mr = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/open-door/memory?q=" + Uri.encode(query), null, 2500);
                    if (mr.ok && mr.body != null) {
                        JSONObject mj = new JSONObject(mr.body);
                        prefs.mergeCoreMemoryFacts(mj.optJSONArray("facts"), mj.optJSONObject("notes"), mj.optJSONObject("preferences"));
                    }
                } catch (Exception ignored) {}
                JSONObject rec = prefs.recallMemoryEntries(query);
                JSONArray facts = rec.optJSONArray("facts");
                JSONArray archHits = rec.optJSONArray("archiveHits");
                StringBuilder summary = new StringBuilder();
                long totF = rec.optLong("totalFacts", facts != null ? facts.length() : 0);
                long totT = rec.optLong("totalTurns", 0);
                if (facts != null && facts.length() > 0) {
                    summary.append("🧠 सेव्ड मेमोरी (").append(totF).append(" facts • ").append(totT).append(" archived turns):\n");
                    for (int i = 0; i < Math.min(10, facts.length()); i++) {
                        summary.append("• ").append(facts.optString(i, "")).append("\n");
                    }
                }
                if (archHits != null && archHits.length() > 0) {
                    summary.append("📅 पुरानी बातचीत रिकॉर्ड:\n");
                    for (int i = 0; i < Math.min(6, archHits.length()); i++) {
                        summary.append("• ").append(archHits.optString(i, "")).append("\n");
                    }
                }
                if (summary.length() == 0) {
                    summary.append("🧠 अभी तक कोई मिलती-जुलती मेमोरी सेव नहीं है।");
                }
                return rec.put("message", summary.toString().trim());
            }
        } catch (Exception e) {
            return err("Memory error: " + e.getMessage());
        }
    }

    public JSONObject handleCloudDeployTool(JSONObject args) {
        try {
            syncCoreDeployKeysSync();
            String act = args.optString("action", "status").trim().toLowerCase(Locale.US);
            boolean isGoogleAct = act.startsWith("gsc_") || act.startsWith("ga_") || "pagespeed".equals(act);
            String toolName = isGoogleAct ? "jarvis_google_workspace" : "jarvis_deploy";

            JSONObject coreBody = new JSONObject().put("name", toolName).put("args", args);
            HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/tools/exec", null, coreBody.toString(), 45000);
            if (r.ok && r.body != null) {
                return new JSONObject(r.body);
            }

            // Direct standalone Android HTTPS fallback when Termux jarvis-core (8080) is offline
            String gh = prefs.getGithubToken();
            String vc = prefs.getVercelToken();
            String gk = prefs.getGoogleCloudApiKey();
            if ("status".equals(act)) {
                JSONObject out = new JSONObject().put("success", true);
                JSONObject g = new JSONObject().put("configured", !gh.isEmpty());
                if (!gh.isEmpty()) {
                    Map<String, String> h = new HashMap<>();
                    h.put("Authorization", "Bearer " + gh);
                    h.put("User-Agent", "jarvis-apk");
                    HttpJson.Resp gr = HttpJson.get("https://api.github.com/user", h, 7000);
                    g.put("ok", gr.ok);
                    if (gr.ok && gr.body != null) g.put("login", new JSONObject(gr.body).optString("login", ""));
                }
                JSONObject v = new JSONObject().put("configured", !vc.isEmpty());
                if (!vc.isEmpty()) {
                    Map<String, String> h = new HashMap<>();
                    h.put("Authorization", "Bearer " + vc);
                    HttpJson.Resp vr = HttpJson.get("https://api.vercel.com/v2/user", h, 7000);
                    v.put("ok", vr.ok);
                    if (vr.ok && vr.body != null) {
                        JSONObject u = new JSONObject(vr.body).optJSONObject("user");
                        if (u != null) v.put("username", u.optString("username", ""));
                    }
                }
                return out.put("github", g).put("vercel", v).put("google", new JSONObject().put("configured", !gk.isEmpty()));
            }
            if ("github_create_repo".equals(act)) {
                if (gh.isEmpty()) return err("GitHub token missing in Setup.");
                String name = args.optString("repoName", args.optString("name", "")).trim();
                if (name.isEmpty()) return err("repoName required");
                Map<String, String> h = new HashMap<>();
                h.put("Authorization", "Bearer " + gh);
                h.put("User-Agent", "jarvis-apk");
                String b = new JSONObject().put("name", name)
                    .put("description", args.optString("description", "Deployed by Jarvis"))
                    .put("private", args.optBoolean("isPrivate", false)).toString();
                HttpJson.Resp cr = HttpJson.postJson("https://api.github.com/user/repos", h, b, 12000);
                if (!cr.ok && cr.code != 422) return err("GitHub repo create failed: " + cr.error);
                JSONObject cj = cr.body != null ? new JSONObject(cr.body) : new JSONObject();
                return new JSONObject().put("success", true).put("htmlUrl", cj.optString("html_url", "")).put("fullName", cj.optString("full_name", name));
            }
            if ("vercel_deploy".equals(act)) {
                if (vc.isEmpty()) return err("Vercel token missing in Setup.");
                String html = args.optString("htmlContent", "");
                if (html.isEmpty()) return err("Termux Core (8080) directory deploy ke liye chahiye, ya htmlContent pass karein.");
                String pName = args.optString("projectName", "jarvis-site").toLowerCase(Locale.US).replaceAll("[^a-z0-9-]+", "-");
                Map<String, String> h = new HashMap<>();
                h.put("Authorization", "Bearer " + vc);
                JSONArray files = new JSONArray().put(new JSONObject()
                    .put("file", "index.html")
                    .put("data", Base64.encodeToString(html.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP))
                    .put("encoding", "base64"));
                String payload = new JSONObject().put("name", pName).put("files", files).put("target", "production").toString();
                HttpJson.Resp dr = HttpJson.postJson("https://api.vercel.com/v13/deployments", h, payload, 30000);
                if (!dr.ok) return err("Vercel deploy failed: " + dr.error);
                JSONObject dj = dr.body != null ? new JSONObject(dr.body) : new JSONObject();
                String url = dj.optString("url", "");
                return new JSONObject().put("success", true).put("url", url.isEmpty() ? "" : ("https://" + url)).put("deploymentId", dj.optString("id", ""));
            }
            if ("vercel_add_domain".equals(act)) {
                if (vc.isEmpty()) return err("Vercel token missing in Setup.");
                String proj = args.optString("projectName", "").trim();
                String dom = args.optString("domain", "").trim().toLowerCase(Locale.US);
                if (proj.isEmpty() || dom.isEmpty()) return err("projectName and domain required");
                Map<String, String> h = new HashMap<>();
                h.put("Authorization", "Bearer " + vc);
                String payload = new JSONObject().put("name", dom).toString();
                HttpJson.Resp dr = HttpJson.postJson("https://api.vercel.com/v10/projects/" + Uri.encode(proj) + "/domains", h, payload, 15000);
                if (!dr.ok) return err("Vercel add domain failed: " + dr.error);
                return new JSONObject().put("success", true).put("domain", dom);
            }
            if ("pagespeed".equals(act)) {
                String u = args.optString("url", "").trim();
                if (u.isEmpty() || gk.isEmpty()) return err("url aur Google API Key dono zaroori hain.");
                HttpJson.Resp pr = HttpJson.get("https://www.googleapis.com/pagespeedonline/v5/runPagespeed?url=" + Uri.encode(u) + "&key=" + Uri.encode(gk), null, 25000);
                return new JSONObject().put("success", pr.ok).put("raw", pr.body != null ? pr.body : pr.error);
            }
            return err("Is action ke liye Termux Core (8080) online hona zaroori hai: " + act);
        } catch (Exception e) {
            return err("Cloud Deploy error: " + e.getMessage());
        }
    }

    private void emitCameraFrameUi(String dataUri, boolean active, boolean front) {
        for (UiListener l : uiListeners) {
            mainHandler.post(() -> l.onCameraFrame(dataUri, active, front));
        }
    }

    private JSONObject toggleCameraVideoInternal(boolean enable, boolean front) {
        JSONObject out = new JSONObject();
        try {
            if (!enable) {
                stopCameraVideoInternal();
                return out.put("success", true).put("active", false).put("message", "📷 Live Camera Video बंद कर दिया।");
            }
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                notifyLiveCallState("status", "📷 पहले Camera Permission Allow करें");
                mainHandler.post(() -> Toast.makeText(this, "📷 Permissions में Camera Allow करें!", Toast.LENGTH_LONG).show());
                return err("Camera permission disabled — please allow Camera access in Permissions.");
            }
            if (cameraStreamer == null) {
                cameraStreamer = new CameraVisionStreamer(this);
            }
            cameraVideoActive = true;
            cameraFrontFacing = front;
            startForegroundSafe(liveCallActive || (prefs != null && prefs.isWakeWordEnabled()));
            OAuthManager.notifyAuthChanged(this);
            notifyLiveCallState("status", front ? "📹 Live Front Camera चालू" : "📹 Live Back Camera चालू");

            cameraStreamer.start(front, new CameraVisionStreamer.Callback() {
                @Override
                public void onFrame(byte[] jpegBytes, boolean isFront) {
                    if (!cameraVideoActive) return;
                    long now = System.currentTimeMillis();
                    if (geminiLiveClient != null && geminiLiveClient.isRunning() && (now - lastCameraToLiveAtMs) >= 750L) {
                        if (geminiLiveClient.sendVideoFrameNow(jpegBytes)) {
                            lastCameraToLiveAtMs = now;
                        }
                    }
                    if ((MainActivity.isUiVisible() || voiceSessionVisible) && cameraStreamer != null && cameraStreamer.shouldEmitUiPreview()) {
                        String dataUri = "data:image/jpeg;base64," + Base64.encodeToString(jpegBytes, Base64.NO_WRAP);
                        emitCameraFrameUi(dataUri, true, isFront);
                    }
                }

                @Override
                public void onError(String message) {
                    notifyLiveCallState("status", "⚠️ " + message);
                    stopCameraVideoInternal();
                }
            });
            return out.put("success", true)
                    .put("active", true)
                    .put("front", front)
                    .put("message", front ? "📹 Live Video (Front Camera) चालू हो गया — अब मैं आपको देख सकता हूँ!" : "📹 Live Video (Back Camera) चालू हो गया — जो सामने है मुझे दिख रहा है!");
        } catch (Exception e) {
            stopCameraVideoInternal();
            return err("Camera Video error: " + e.getMessage());
        }
    }

    private JSONObject flipCameraVideoInternal() {
        return toggleCameraVideoInternal(true, !cameraFrontFacing);
    }

    private void stopCameraVideoInternal() {
        boolean wasOn = cameraVideoActive;
        cameraVideoActive = false;
        if (cameraStreamer != null) {
            cameraStreamer.stop();
        }
        if (wasOn) {
            emitCameraFrameUi("", false, cameraFrontFacing);
            OAuthManager.notifyAuthChanged(this);
        }
    }

    private JSONObject handleCameraVideoControl(String rawAction) {
        String act = rawAction == null ? "start_back" : rawAction.trim().toLowerCase(Locale.US);
        if ("stop".equals(act) || "off".equals(act)) {
            return toggleCameraVideoInternal(false, cameraFrontFacing);
        }
        if ("flip".equals(act) || "switch".equals(act)) {
            return flipCameraVideoInternal();
        }
        if ("status".equals(act)) {
            try {
                return new JSONObject().put("success", true).put("active", cameraVideoActive).put("front", cameraFrontFacing);
            } catch (Exception e) { return err(e.getMessage()); }
        }
        if ("start_front".equals(act) || "front".equals(act) || "selfie".equals(act)) {
            return toggleCameraVideoInternal(true, true);
        }
        if ("capture_describe".equals(act)) {
            if (!cameraVideoActive) toggleCameraVideoInternal(true, cameraFrontFacing);
            try { Thread.sleep(900); } catch (InterruptedException ignored) {}
            byte[] snap = getLatestCameraJpeg();
            if (snap != null && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                geminiLiveClient.sendVideoFrameNow(snap);
            }
            try {
                return new JSONObject().put("success", snap != null && snap.length > 0)
                        .put("message", snap != null ? "Live camera frame captured and streamed to Jarvis vision." : "Camera warming up — ek second dobara dekhein.");
            } catch (Exception e) { return err(e.getMessage()); }
        }
        return toggleCameraVideoInternal(true, false);
    }

    public static void speakExternal(Context ctx, String text) {
        if (ctx == null || text == null || text.trim().isEmpty()) return;
        if (instance != null) {
            instance.speakHindiOrEn(text.trim(), "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
            return;
        }
        try {
            Intent svc = new Intent(ctx, JarvisForegroundService.class);
            svc.setAction(ACTION_SPEAK_EXTERNAL);
            svc.putExtra("text", text.trim());
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(svc);
            else ctx.startService(svc);
        } catch (Exception ignored) {}
    }

    public static JSONObject callCompanionJarvisOsMcp(Context ctx, String method, String toolName, JSONObject args) {
        try {
            if (ctx == null) return new JSONObject().put("success", false).put("error", "Null context");
            PackageManager pm = ctx.getPackageManager();
            if (pm.resolveContentProvider("com.israil.jarvisos.mcp.provider", 0) == null) {
                return new JSONObject().put("success", false).put("error", "JarvisOS Companion MCP provider unavailable — install latest JarvisOS APK.");
            }
            if (pm.checkSignatures(ctx.getPackageName(), "com.israil.jarvisos") != PackageManager.SIGNATURE_MATCH) {
                return new JSONObject().put("success", false).put("error", "APK signature mismatch with com.israil.jarvisos");
            }
            String m = (method == null || method.trim().isEmpty()) ? "tools/call" : method.trim();
            JSONObject params = "tools/call".equals(m)
                    ? new JSONObject().put("name", toolName == null ? "" : toolName).put("arguments", args == null ? new JSONObject() : args)
                    : (args == null ? new JSONObject() : args);
            JSONObject rpc = new JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", m).put("params", params);
            android.os.Bundle resB = ctx.getContentResolver().call(
                    Uri.parse("content://com.israil.jarvisos.mcp.provider"),
                    "mcp_rpc",
                    rpc.toString(),
                    null);
            if (resB == null) {
                return new JSONObject().put("success", false).put("error", "No MCP response from JarvisOS");
            }
            String jsonStr = resB.getString("json", "{}");
            JSONObject parsed = jsonStr.trim().startsWith("{") ? new JSONObject(jsonStr) : new JSONObject().put("raw", jsonStr);
            parsed.put("success", resB.getBoolean("ok", true) && !parsed.has("error"));
            return parsed;
        } catch (Exception e) {
            try { return new JSONObject().put("success", false).put("error", String.valueOf(e.getMessage())); }
            catch (Exception ignored) { return new JSONObject(); }
        }
    }

    public static JSONObject executeAssistantDeviceCmd(Context ctx, String action, JSONObject args) {
        if (instance != null) {
            return instance.executeLiveTool(action, args != null ? args : new JSONObject());
        }
        return new JSONObject();
    }

    private void handleIncomingServerMessage(String raw) {
        try {
            JSONObject msg = new JSONObject(raw);
            String type = msg.optString("type", "");
            if ("device_command".equals(type)) {
                handleDeviceCommand(msg.optString("requestId", ""), msg.optString("action", ""),
                        msg.optJSONObject("payload") != null ? msg.optJSONObject("payload") : new JSONObject());
                return;
            }
            if (overlayHud != null) overlayHud.handleServerEvent(msg);

            if ("agy_login_done".equals(type)) {
                agyLoginPending = false;
                prefs.setAntiGravityConnected(true);
                speakHindiOrEn("एंटीग्रेविटी साइन-इन सफलतापूर्वक पूरा हो गया!", "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
            } else if ("agy_account_switched".equals(type)) {
                prefs.setAntiGravityConnected(true);
                speakHindiOrEn("एंटीग्रेविटी अकाउंट बदलकर काम जारी कर दिया है!", "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
            } else if ("agy_login_url".equals(type)) {
                String loginUrl = msg.optString("loginUrl", "").trim();
                if (!loginUrl.isEmpty()) {
                    agyLoginPending = true;
                    lastSubmittedOAuthCode = "";
                    mainHandler.post(() -> {
                        try {
                            Toast.makeText(JarvisForegroundService.this, "Chrome में Google Sign-In खुल रहा है (ऑटो-कनेक्ट होगा)...", Toast.LENGTH_SHORT).show();
                            Intent u = new Intent(Intent.ACTION_VIEW, Uri.parse(loginUrl));
                            u.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(u);
                        } catch (Exception ignored) {}
                    });
                    startAgyOAuthAutoWatcher(prefs.getTermuxHttpUrl());
                }
            } else if ("agy_preview".equals(type)) {
                String ans = msg.optString("content", "");
                boolean needsLogin = msg.optBoolean("needsLogin", false);
                boolean syncHandled = msg.optBoolean("voiceSync", false);
                if (needsLogin) {
                    prefs.setAntiGravityConnected(false);
                }
                if (!ans.isEmpty() && !syncHandled) {
                    String spoken = msg.optString("spokenContent", "");
                    if (spoken.isEmpty()) spoken = cleanSpeechText(ans, 2800);
                    if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                        notifyLiveCallState("bot", "🪐 AntiGravity: " + spoken);
                        geminiLiveClient.sendTextTurn("[AntiGravity Reply — Speak this real verified result clearly to the user in Hinglish]: " + spoken);
                    } else if (liveCallActive || prefs.isAutoSpeakAlerts()) {
                        notifyLiveCallState("bot", "🪐 AntiGravity: " + spoken);
                        speakHindiOrEn((needsLogin ? "एंटीग्रेविटी लॉगिन जरूरी है। " : "") + spoken, liveCallActive ? "jarvis_call_tts" : "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
                    } else {
                        notifyLiveCallState("bot", "🪐 AntiGravity: " + spoken);
                    }
                }
            } else if ("agy_error".equals(type)) {
                String errTxt = msg.optString("error", "AntiGravity error");
                if (msg.optBoolean("needsLogin", false)) prefs.setAntiGravityConnected(false);
                if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                    notifyLiveCallState("bot", "⚠️ AntiGravity: " + errTxt);
                    geminiLiveClient.sendTextTurn("[System Alert] AntiGravity reported: " + errTxt);
                } else if (liveCallActive) {
                    notifyLiveCallState("bot", "⚠️ AntiGravity: " + errTxt);
                    speakHindiOrEn("एंटीग्रेविटी में दिक्कत आई: " + errTxt, "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
                }
            } else if ("mission_event".equals(type)) {
                String sub = msg.optString("subType", "");
                if ("mission_completed".equals(sub) || "mission_failed".equals(sub)) {
                    String spoken = msg.optString("spokenContent", "");
                    if (spoken.isEmpty()) {
                        JSONObject mo = msg.optJSONObject("mission");
                        if (mo != null) spoken = cleanSpeechText(mo.optString("finalSummary", ""), 2200);
                    }
                    if (!spoken.isEmpty()) {
                        String prefix = "mission_completed".equals(sub) ? "🧠 Long Mission पूरा हुआ: " : "⚠️ Long Mission: ";
                        if (geminiLiveClient != null && geminiLiveClient.isRunning()) {
                            notifyLiveCallState("bot", prefix + spoken);
                            geminiLiveClient.sendTextTurn("[Autonomous Mission Update] Tell the user clearly in Hindi/Hinglish: " + spoken);
                        } else if (liveCallActive || prefs.isAutoSpeakAlerts()) {
                            notifyLiveCallState("bot", prefix + spoken);
                            speakHindiOrEn(prefix + spoken, "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
                        } else {
                            notifyLiveCallState("bot", prefix + spoken);
                        }
                    }
                }
            } else if ("apk_update_ready".equals(type)) {
                if (liveCallActive || prefs.isAutoSpeakAlerts()) {
                    speakHindiOrEn("नया जार्विस अपडेट तैयार है, इंस्टॉल करने के लिए अपडेट दबाएँ।", "jarvis_tts", TextToSpeech.QUEUE_FLUSH);
                }
            }

            for (UiListener l : uiListeners) mainHandler.post(() -> l.onServerEvent(msg));
        } catch (Exception ignored) {}
    }

    private void handleDeviceCommand(String requestId, String action, JSONObject payload) {
        rpcExecutor.execute(() -> {
            JSONObject result = new JSONObject();
            try {
                switch (action) {
                    case "screen_read": {
                        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                        result = (acc == null) ? err("Accessibility disabled") : acc.readScreen(payload.optInt("maxNodes", 80));
                        break;
                    }
                    case "ui_action": {
                        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                        result = (acc == null) ? err("Accessibility disabled") : acc.performAction(payload);
                        break;
                    }
                    case "screenshot":
                    case "capture_screenshot": {
                        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                        if (acc == null) {
                            result = err("Accessibility disabled");
                        } else {
                            JSONObject sReq = new JSONObject(payload.toString()).put("action", "screenshot");
                            result = acc.performAction(sReq);
                        }
                        break;
                    }
                    case "apps_list": {
                        JSONArray apps = queryInstalledApps(payload.optString("query", ""));
                        result.put("success", true).put("count", apps.length()).put("apps", apps);
                        break;
                    }
                    case "apps_launch": result = launchAppByTarget(payload.optString("target", "")); break;
                    case "net_voip_call": {
                        result = placeNetVoipCall(
                                payload.optString("action", payload.optString("platform", "webrtc")),
                                payload.optString("target", ""),
                                payload.optString("roomName", ""));
                        break;
                    }
                    case "app_search_open": {
                        String m = openAppSearchOrUrl(payload.optString("app", "browser"), payload.optString("query", ""));
                        result.put("success", true).put("message", m);
                        break;
                    }
                    case "jarvis_app_control": {
                        result = handleJarvisAppControl(
                                payload.optString("action", "open_app"),
                                payload.optString("target", ""),
                                payload.optString("value", ""));
                        break;
                    }
                    case "cloud_deploy_manage": {
                        result = handleCloudDeployTool(payload);
                        break;
                    }
                    case "camera_video_control": {
                        result = handleCameraVideoControl(payload.optString("action", "start_back"));
                        break;
                    }
                    case "dial": {
                        String m = placePhoneCall(payload.optString("number", ""), payload.optString("message", ""));
                        result.put("success", true).put("message", m);
                        break;
                    }
                    case "answer_call": {
                        String m = answerPhoneCallWithSpeaker();
                        result.put("success", true).put("message", m);
                        break;
                    }
                    case "tts": {
                        String t = payload.optString("text", "");
                        speakHindiOrEn(t, "jarvis_native_tts", TextToSpeech.QUEUE_FLUSH);
                        result.put("success", !t.isEmpty());
                        break;
                    }
                    case "device_status": result = getNativeDeviceStatus(); break;
                    case "volume": {
                        String stream = payload.optString("stream", "music");
                        if (!payload.has("value")) {
                            result = getNativeVolumeSnapshot().put("success", true);
                        } else {
                            int v = payload.optInt("value", -1);
                            String vStr = payload.optString("value", "");
                            result = JarvisSystemController.executeSetting(this, "volume_" + stream, vStr, v);
                        }
                        break;
                    }
                    case "media_control": {
                        result = JarvisSystemController.dispatchMediaControl(this, payload.optString("command", "play-pause"));
                        break;
                    }
                    case "open_settings": {
                        result = JarvisSystemController.openSettingsPage(this, payload.optString("page", "main"));
                        break;
                    }
                    case "notifications_list": {
                        JarvisNotificationService nSvc = JarvisNotificationService.getInstance();
                        if (nSvc == null) {
                            result.put("success", false).put("enabled", false).put("notifications", new JSONArray())
                                    .put("error", "Notification Listener disabled");
                        } else {
                            JSONArray notifs = nSvc.listActiveNotifications(payload.optInt("limit", 25));
                            result.put("success", true).put("enabled", true).put("count", notifs.length()).put("notifications", notifs);
                        }
                        break;
                    }
                    case "notif_reply": {
                        JarvisNotificationService nSvc = JarvisNotificationService.getInstance();
                        result = nSvc == null ? err("Notification Listener disabled")
                                : nSvc.replyToNotification(payload.optString("keyOrApp", ""), payload.optString("replyText", ""));
                        break;
                    }
                    case "notif_dismiss": {
                        JarvisNotificationService nSvc = JarvisNotificationService.getInstance();
                        result = nSvc == null ? err("Notification Listener disabled")
                                : nSvc.dismissNotification(payload.optString("keyOrApp", ""));
                        break;
                    }
                    case "sms_list": {
                        result = JarvisSystemController.readSmsList(this, payload.optInt("limit", 12));
                        break;
                    }
                    case "call_log": {
                        result = JarvisSystemController.readCallLogs(this, payload.optInt("limit", 12));
                        break;
                    }
                    case "storage_info": {
                        result = JarvisSystemController.getStorageInfoJson(this);
                        break;
                    }
                    case "downloads_list": {
                        result = JarvisSystemController.listRecentDownloads(payload.optInt("limit", 25));
                        break;
                    }
                    case "alarm_timer": {
                        result = JarvisSystemController.handleAlarmOrTimer(this, payload);
                        break;
                    }
                    case "calendar_reminder": {
                        result = JarvisSystemController.createCalendarReminder(this, payload);
                        break;
                    }
                    case "contacts_search": {
                        result = JarvisSystemController.searchContactsJson(this, payload.optString("query", ""), payload.optInt("limit", 15));
                        break;
                    }
                    case "send_message": {
                        result = sendDirectMessage(
                                payload.optString("target", ""),
                                payload.optString("message", payload.optString("text", "")),
                                payload.optString("platform", "auto"));
                        break;
                    }
                    case "brightness": {
                        result = JarvisSystemController.executeSetting(
                                this, "brightness", payload.optString("value", "65"), payload.optInt("amount", -1));
                        break;
                    }
                    case "system_setting": {
                        result = JarvisSystemController.executeSetting(
                                this,
                                payload.optString("setting", ""),
                                payload.optString("value", ""),
                                payload.optInt("amount", -1));
                        break;
                    }
                    case "clipboard_get": {
                        result = readClipboardBlocking();
                        break;
                    }
                    case "clipboard_set": {
                        result = writeClipboardBlocking(payload.optString("text", ""));
                        break;
                    }
                    case "toast": {
                        String t = payload.optString("text", "");
                        if (!t.isEmpty()) mainHandler.post(() -> Toast.makeText(JarvisForegroundService.this, t, Toast.LENGTH_SHORT).show());
                        result.put("success", !t.isEmpty()).put("message", t.isEmpty() ? "Empty toast" : "Toast displayed");
                        break;
                    }
                    case "torch": result = setTorchState(payload.optBoolean("enabled", false)); break;
                    case "vibrate": {
                        Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                        if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE));
                        result.put("success", v != null);
                        break;
                    }
                    case "open_url": {
                        Intent u = new Intent(Intent.ACTION_VIEW, Uri.parse(payload.optString("url", "")));
                        u.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(u);
                        result.put("success", true);
                        break;
                    }
                    case "game_control": {
                        result = handleGameControlTool(
                                payload.optString("action", "start_play"),
                                payload.optString("game", ""),
                                payload.optString("goal", ""));
                        break;
                    }
                    default: result = err("Unknown action: " + action);
                }
            } catch (Exception e) { result = err(e.getMessage()); }

            try {
                JSONObject resp = new JSONObject().put("type", "device_response").put("requestId", requestId).put("result", result);
                if (bridgeClient != null) bridgeClient.sendText(resp.toString());
            } catch (Exception ignored) {}
        });
    }

    private JSONObject err(String msg) {
        JSONObject o = new JSONObject();
        try { o.put("success", false).put("error", msg); } catch (Exception ignored) {}
        return o;
    }

    private JSONArray queryInstalledApps(String query) {
        JSONArray arr = new JSONArray();
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);
        List<JSONObject> list = new ArrayList<>();
        String q = query != null ? query.trim().toLowerCase() : "";
        for (ResolveInfo ri : resolved) {
            try {
                String pkg = ri.activityInfo.packageName;
                String label = ri.loadLabel(pm).toString();
                if (!q.isEmpty() && !label.toLowerCase().contains(q) && !pkg.toLowerCase().contains(q)) continue;
                list.add(new JSONObject().put("label", label).put("packageName", pkg));
            } catch (Exception ignored) {}
        }
        Collections.sort(list, Comparator.comparing(o -> o.optString("label", "").toLowerCase()));
        for (JSONObject item : list) arr.put(item);
        return arr;
    }

    private JSONObject launchAppByTarget(String target) throws Exception {
        return launchAppByTarget(target, JarvisAccessibilityService.isBankingOrPaymentPackage(target));
    }

    private JSONObject launchAppByTarget(String target, boolean freshTask) throws Exception {
        if (target == null || target.trim().isEmpty()) return err("App name empty");
        PackageManager pm = getPackageManager();
        String q = target.trim().toLowerCase(Locale.US);
        int flags = Intent.FLAG_ACTIVITY_NEW_TASK;
        if (freshTask) {
            flags |= Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_CLEAR_TASK;
        }
        if (q.contains("free fire max") || q.contains("ff max") || "free fire".equals(q)) {
            for (String ffPkg : new String[]{"com.dts.freefiremax", "com.dts.freefireth"}) {
                Intent ff = pm.getLaunchIntentForPackage(ffPkg);
                if (ff != null) {
                    ff.addFlags(flags);
                    startActivity(ff);
                    return new JSONObject().put("success", true).put("label", ffPkg).put("packageName", ffPkg);
                }
            }
        }
        Intent direct = pm.getLaunchIntentForPackage(target.trim());
        if (direct != null) {
            direct.addFlags(flags);
            startActivity(direct);
            return new JSONObject().put("success", true).put("message", "Launched " + target).put("packageName", target.trim());
        }
        JSONArray apps = queryInstalledApps("");
        for (int i = 0; i < apps.length(); i++) {
            JSONObject app = apps.getJSONObject(i);
            String label = app.optString("label", "");
            String pkg = app.optString("packageName", "");
            if (label.equalsIgnoreCase(q) || label.toLowerCase().contains(q) || pkg.toLowerCase().contains(q)) {
                Intent intent = pm.getLaunchIntentForPackage(pkg);
                if (intent != null) {
                    intent.addFlags(flags);
                    startActivity(intent);
                    return new JSONObject().put("success", true).put("label", label).put("packageName", pkg);
                }
            }
        }
        return err("ऐप नहीं मिला: " + target);
    }

    private JSONObject handleGameControlTool(String rawAction, String rawGame, String rawGoal) {
        JSONObject res = new JSONObject();
        try {
            String act = rawAction == null ? "start_play" : rawAction.trim().toLowerCase(Locale.US);
            String game = rawGame == null ? "" : rawGame.trim();
            String goal = rawGoal == null ? "" : rawGoal.trim();

            if ("stop_play".equals(act) || "stop".equals(act)) {
                if (gameAgent != null) gameAgent.stop("गेम खेलना बंद कर दिया।");
                stopScreenStreamAndDropFgs();
                return res.put("success", true).put("message", "गेम असिस्टेंट रोक दिया गया।");
            }
            if ("tactical_command".equals(act) || "tactical_order".equals(act) || "voice_order".equals(act)) {
                boolean ok = gameAgent != null && gameAgent.injectTacticalCommand(goal);
                return res.put("success", ok).put("message", ok ? ("⚡ एक्शन: " + goal) : "कोई गेम अभी नहीं चल रहा है।");
            }

            if ("status".equals(act)) {
                boolean p = gameAgent != null && gameAgent.isPlaying();
                return res.put("success", true)
                        .put("playing", p)
                        .put("alwaysWatchScreen", prefs != null && prefs.isAlwaysWatchScreen())
                        .put("game", gameAgent != null ? gameAgent.getActiveGameName() : "")
                        .put("message", gameAgent != null ? gameAgent.getStatusText() : "Idle");
            }
            if ("always_watch_on".equals(act) || "always_watch_off".equals(act)) {
                boolean on = "always_watch_on".equals(act);
                if (prefs != null) prefs.setAlwaysWatchScreen(on);
                if (on && liveCallActive && geminiLiveClient != null && geminiLiveClient.isRunning()) {
                    startContinuousScreenWatch();
                } else if (!on) {
                    stopContinuousScreenWatch();
                    watchKeepMediaProjection = false;
                }
                OAuthManager.notifyAuthChanged(this);
                return res.put("success", true)
                        .put("alwaysWatchScreen", on)
                        .put("message", on ? "👁️ Always-On Continuous Screen Watch चालू है!" : "👁️ Screen Watch बंद कर दिया।");
            }
            if ("turbo_screen_watch".equals(act)) {
                if (prefs != null) prefs.setAlwaysWatchScreen(true);
                if (screenStream != null && !screenStream.isStreaming()) {
                    Intent pi = new Intent(this, ScreenCaptureActivity.class);
                    pi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    pi.putExtra("game", "__watch_only__");
                    pi.putExtra("goal", "Continuous live vision");
                    startActivity(pi);
                }
                return res.put("success", true).put("message", "📹 20 FPS Turbo Screen Watch परमिशन प्रॉम्प्ट खोल दिया है।");
            }

            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
            if ("inspect_screen_visual".equals(act) || "see_screen".equals(act)) {
                if (acc == null) {
                    byte[] assistJpeg = getRecentAssistScreenshot(90000L);
                    if (assistJpeg != null && assistJpeg.length > 0) {
                        boolean pushed = geminiLiveClient != null && geminiLiveClient.isRunning()
                                && geminiLiveClient.sendVideoFrame(assistJpeg);
                        return res.put("success", true)
                                .put("frameSentToLive", pushed)
                                .put("source", "assist_screenshot")
                                .put("screen", "Assistant Power-Button Screenshot (" + (assistJpeg.length / 1024) + " KB)")
                                .put("message", pushed
                                        ? "Assistant स्क्रीनशॉट देख लिया है (Accessibility की जरूरत नहीं पड़ी)।"
                                        : "Assistant स्क्रीनशॉट कैप्चर तैयार है।");
                    }
                    return err("स्क्रीन देखने के लिए Power बटन (Digital Assistant) या Accessibility चालू करें।");
                }
                JarvisAccessibilityService.ScreenShotData shot = acc.captureScreenshotJpeg(720, 68);
                if (!shot.success || shot.jpegBytes == null) {
                    return err(shot.error);
                }
                boolean pushedLive = geminiLiveClient != null && geminiLiveClient.isRunning()
                        && geminiLiveClient.sendVideoFrameNow(shot.jpegBytes);
                return res.put("success", true)
                        .put("width", shot.screenWidth)
                        .put("height", shot.screenHeight)
                        .put("frameSentToLive", pushedLive)
                        .put("screen", acc.readCompactScreenSummary(16))
                        .put("message", pushedLive
                                ? "लाइव स्क्रीन इमेज (" + shot.screenWidth + "x" + shot.screenHeight + ") देख ली है।"
                                : "स्क्रीन कैप्चर हो गई (" + shot.screenWidth + "x" + shot.screenHeight + ")।");
            }

            int delayMs = 800;
            if (!game.isEmpty()) {
                String activePkg = "";
                if (acc != null) {
                    activePkg = acc.readScreen(4).optString("packageName", "").toLowerCase(Locale.US);
                }
                String gLow = game.toLowerCase(Locale.US).replaceAll("\\s+", "");
                boolean alreadyOpen = !activePkg.isEmpty() && activePkg.replace(".", "").contains(gLow);
                if (!alreadyOpen) {
                    JSONObject lr = launchAppByTarget(game);
                    if (!lr.optBoolean("success", false)) {
                        return err("फ़ोन में \"" + game + "\" गेम नहीं मिला—कृपया गेम खुद खोलकर फिर 'गेम खेलो' बोलें।");
                    }
                    delayMs = 2200;
                }
            }

            if (gameAgent == null) return err("Game engine uninitialized");
            if ("play_one_move".equals(act) || "one_move".equals(act)) {
                if (delayMs > 1200) {
                    try { Thread.sleep(delayMs); } catch (InterruptedException ignored) {}
                }
                return gameAgent.playSingleTurnSync(game, goal);
            }
            return gameAgent.startContinuous(game, goal, delayMs);
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    private void stopScreenStreamAndDropFgs() {
        boolean wasActive = mediaProjectionActive;
        mediaProjectionActive = false;
        watchKeepMediaProjection = false;
        if (screenStream != null) {
            screenStream.stopCapture();
        }
        if (wasActive) {
            try { startForegroundSafe(prefs != null && (prefs.isWakeWordEnabled() || liveCallActive)); } catch (Exception ignored) {}
        }
    }

    private JSONObject handleDynamicSkillTool(JSONObject args) {
        try {
            String act = args.optString("action", "list").trim().toLowerCase(Locale.US);
            switch (act) {
                case "build_tool":
                case "add":
                case "create":
                case "update": {
                    JSONObject res = JarvisDynamicSkillEngine.addOrUpdateSkill(this, args);
                    if (res.optBoolean("success", false)) {
                        JSONObject sk = res.optJSONObject("skill");
                        OAuthManager.notifyAuthChanged(this);
                        if (geminiLiveClient != null && geminiLiveClient.isRunning() && sk != null) {
                            geminiLiveClient.sendTextTurn("[Hot Skill Added Live]: " + sk.optString("name") + " -> " + sk.optString("instructions", sk.optString("description")));
                        }
                        if (sk != null) {
                            rpcExecutor.execute(() -> HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/skills/hot-install", null, sk.toString(), 4000));
                        }
                    }
                    return res;
                }
                case "install_github_skill":
                case "install": {
                    String q = args.optString("query", args.optString("name", args.optString("id", ""))).trim();
                    JSONObject res = JarvisDynamicSkillEngine.installFromGitHubCatalog(this, prefs.getTermuxHttpUrl(), q);
                    if (res.optBoolean("success", false)) {
                        OAuthManager.notifyAuthChanged(this);
                        JSONObject sk = res.optJSONObject("skill");
                        if (geminiLiveClient != null && geminiLiveClient.isRunning() && sk != null) {
                            geminiLiveClient.sendTextTurn("[GitHub Skill Installed Live]: " + sk.optString("name") + " -> " + sk.optString("instructions", ""));
                        }
                    }
                    return res;
                }
                case "run": {
                    String idOrQuery = args.optString("id", args.optString("query", args.optString("name", ""))).trim();
                    JSONObject sk = JarvisDynamicSkillEngine.findSkill(this, idOrQuery);
                    if (sk == null) return err("Skill not found: " + idOrQuery + ". Use manage_dynamic_skill(action='add') to create it first.");
                    return JarvisDynamicSkillEngine.executeSkill(this, sk);
                }
                case "remove":
                case "delete": {
                    JSONObject r = JarvisDynamicSkillEngine.removeSkill(this, args.optString("id", args.optString("name", args.optString("query", ""))));
                    OAuthManager.notifyAuthChanged(this);
                    return r;
                }
                case "list":
                default: {
                    JSONArray all = JarvisDynamicSkillEngine.loadAll(this);
                    return new JSONObject().put("success", true).put("count", all.length()).put("skills", all);
                }
            }
        } catch (Exception e) {
            return err("Dynamic skill error: " + e.getMessage());
        }
    }

    private JSONObject readClipboardBlocking() {
        final JSONObject res = new JSONObject();
        final CountDownLatch latch = new CountDownLatch(1);
        mainHandler.post(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                String txt = "";
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(JarvisForegroundService.this);
                    if (cs != null) txt = cs.toString();
                }
                res.put("success", true).put("text", txt).put("message", txt.isEmpty() ? "Clipboard खाली है।" : ("📋 Clipboard: " + txt));
            } catch (Exception e) {
                try { res.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
            } finally {
                latch.countDown();
            }
        });
        try { latch.await(1500, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
        return res;
    }

    private JSONObject writeClipboardBlocking(String text) {
        final JSONObject res = new JSONObject();
        final CountDownLatch latch = new CountDownLatch(1);
        mainHandler.post(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null) {
                    res.put("success", false).put("error", "ClipboardManager unavailable");
                } else {
                    cm.setPrimaryClip(ClipData.newPlainText("JARVIS", text == null ? "" : text));
                    res.put("success", true).put("message", "📋 टेक्स्ट Clipboard में कॉपी कर दिया।");
                }
            } catch (Exception e) {
                try { res.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
            } finally {
                latch.countDown();
            }
        });
        try { latch.await(1500, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
        return res;
    }

    private JSONObject getNativeVolumeSnapshot() throws Exception {
        JSONObject vol = new JSONObject();
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            int mCur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int mMax = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            vol.put("music", mCur).put("maxMusic", mMax).put("musicPct", Math.round((mCur * 100f) / mMax));
            vol.put("ring", am.getStreamVolume(AudioManager.STREAM_RING))
                    .put("maxRing", Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_RING)));
            vol.put("alarm", am.getStreamVolume(AudioManager.STREAM_ALARM))
                    .put("maxAlarm", Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_ALARM)));
            vol.put("ringerMode", am.getRingerMode());
        }
        return vol;
    }

    private JSONObject getNativeDeviceStatus() throws Exception {
        JSONObject res = new JSONObject().put("success", true);
        BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        if (bm != null) {
            res.put("battery", new JSONObject()
                .put("percentage", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
                .put("is_charging", bm.isCharging()));
        }
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null) res.put("wifi", new JSONObject().put("enabled", wm.isWifiEnabled()));
        res.put("volume", getNativeVolumeSnapshot());
        res.put("storage", JarvisSystemController.getStorageInfoJson(this));
        return res;
    }

    private JSONObject setTorchState(boolean enabled) throws Exception {
        CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        if (cm == null) return err("CameraManager unavailable");
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            if (Boolean.TRUE.equals(ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) {
                cm.setTorchMode(id, enabled);
                return new JSONObject().put("success", true);
            }
        }
        return err("No flash found");
    }

    private void notifyConnectionChanged(boolean connected) {
        for (UiListener l : uiListeners) mainHandler.post(() -> l.onBridgeConnectionChanged(connected));
    }

    private void notifyLiveAudioLevels(float inAmp, float outAmp) {
        for (UiListener l : uiListeners) {
            mainHandler.post(() -> l.onLiveAudioLevel(inAmp, outAmp));
        }
    }

    private void notifyLiveEngineInfo(String engine, String detail) {
        for (UiListener l : uiListeners) {
            mainHandler.post(() -> l.onLiveEngineInfo(engine, detail));
        }
    }

    private void notifyLiveStreamText(String role, String text, boolean isInterim, boolean isFinalTurn) {
        if (overlayHud != null && !voiceSessionVisible) {
            overlayHud.updateLiveCaption(role, text, isInterim, isFinalTurn);
        }
        for (UiListener l : uiListeners) {
            mainHandler.post(() -> l.onLiveStreamText(role, text, isInterim, isFinalTurn));
        }
    }

    private void notifyLiveCallState(String role, String text) {
        boolean muted = (geminiLiveClient != null && geminiLiveClient.isRunning())
                ? geminiLiveClient.isMuted()
                : (wakeWordManager != null && wakeWordManager.isMuted());
        for (UiListener l : uiListeners) {
            mainHandler.post(() -> l.onLiveCallChanged(liveCallActive, muted, speakerActive, role, text));
        }
    }
}
