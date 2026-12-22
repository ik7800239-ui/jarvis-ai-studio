package com.auto2d.studio;

import android.content.Context;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * High-Speed Screen-Vision Game Playing Engine for Jarvis:
 * - Supports Turn-Based Board/Puzzle Games & Universal Any-App Tasks
 * - Dedicated Dual-Thread Turbo Shooter Engine for Free Fire MAX:
 *   1) ~20 FPS MediaProjection frame buffer + <5ms on-device target center tracking
 *   2) Pipelined Cloud Vision (thinkingBudget=0, cached Flash-Lite model, 448px JPEG) for HUD auto-calibration & tactics
 *   3) Simultaneous Multi-Touch strafe + drag-headshot burst + <15ms live voice tactical override
 */
public class JarvisGameAgent {

    public interface HostBridge {
        void onGameStateChanged(boolean active, String gameName, String statusText);
        void onGameSpeak(String speech);
        void onGameLog(String line);
        void onFrameCaptured(byte[] jpegBytes);
        default void onShooterStreamNeeded(String gameName, String goal) {}
    }

    private static final int MAX_CONTINUOUS_TURNS = 120;
    private static final int MAX_SHOOTER_DURATION_MS = 18 * 60 * 1000;

    private final Context context;
    private final StudioPrefs prefs;
    private final HostBridge host;

    private volatile JarvisScreenStream screenStream;
    private volatile String cachedFastVisionModel = "";

    private final AtomicBoolean playing = new AtomicBoolean(false);
    private final AtomicInteger sessionSeq = new AtomicInteger(0);
    private volatile String activeGameName = "";
    private volatile String lastStatus = "Idle";
    private Thread workerThread;
    private Thread cloudVisionThread;

    private final ShooterState shooterState = new ShooterState();
    private final ConcurrentLinkedQueue<String> tacticalQueue = new ConcurrentLinkedQueue<>();

    public JarvisGameAgent(Context context, StudioPrefs prefs, HostBridge host) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
        this.host = host;
    }

    public void setScreenStream(JarvisScreenStream stream) {
        this.screenStream = stream;
    }

    public boolean isPlaying() {
        return playing.get();
    }

    public String getActiveGameName() {
        return activeGameName;
    }

    public String getStatusText() {
        return lastStatus;
    }

    /**
     * Instantly queues a spoken tactical Free Fire MAX order (<15ms latency).
     */
    public boolean injectTacticalCommand(String rawVoiceOrder) {
        if (!playing.get() || rawVoiceOrder == null || rawVoiceOrder.trim().isEmpty()) return false;
        tacticalQueue.offer(rawVoiceOrder.trim());
        if (host != null) {
            host.onGameLog("🎙️ Quick Order: " + rawVoiceOrder.trim());
        }
        return true;
    }

    public void stop(String reason) {
        sessionSeq.incrementAndGet();
        boolean wasPlaying = playing.getAndSet(false);
        tacticalQueue.clear();
        shooterState.reset();
        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
        if (acc != null) {
            acc.releaseContinuousSticks();
        }
        Thread t = workerThread;
        workerThread = null;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
        }
        Thread ct = cloudVisionThread;
        cloudVisionThread = null;
        if (ct != null && ct != Thread.currentThread()) {
            ct.interrupt();
        }
        String r = (reason == null || reason.trim().isEmpty()) ? "गेम असिस्टेंट रोक दिया गया।" : reason.trim();
        lastStatus = r;
        if (host != null) {
            host.onGameStateChanged(false, activeGameName, r);
            if (wasPlaying) {
                host.onGameLog("🎮 " + r);
            }
        }
        activeGameName = "";
    }

    public JSONObject startContinuous(String gameName, String goal, int initialDelayMs) {
        return launchSession(gameName, goal, MAX_CONTINUOUS_TURNS, Math.max(400, initialDelayMs), false);
    }

    public JSONObject startUniversalTask(String targetApp, String goal, int initialDelayMs) {
        return launchSession(targetApp, goal, 24, Math.max(250, initialDelayMs), true);
    }

    public JSONObject playSingleTurnSync(String gameName, String goal) {
        JSONObject out = new JSONObject();
        try {
            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
            if (acc == null) {
                return out.put("success", false).put("error", "कृपया Accessibility में 'Jarvis UI & Screen Control' चालू करें।");
            }
            String gLabel = cleanGameLabel(gameName);
            TurnOutcome res = executeOneVisionTurn(acc, 1, gLabel, goal == null ? "" : goal,
                    new ArrayDeque<>(), 0, "", false);
            out.put("success", res.ok);
            out.put("game", !res.detectedGame.isEmpty() ? res.detectedGame : gLabel);
            out.put("observation", res.observation);
            out.put("actionsExecuted", res.actionsExecuted);
            out.put("message", res.ok
                    ? ("🎮 " + (res.speech.isEmpty() ? res.observation : res.speech))
                    : res.error);
            if (!res.ok && res.error != null) out.put("error", res.error);
        } catch (Exception e) {
            try { out.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    /**
     * Resolves a failed Accessibility tap/hold visually using live screenshot + Vision AI,
     * executing a single normalized tap/long_press OR escalating to multi-step Universal Agent.
     */
    public JSONObject resolveSingleUiStepSync(JarvisAccessibilityService acc, String requestedAct, String targetHint, String goalHint) {
        JSONObject out = new JSONObject();
        try {
            if (acc == null) {
                return out.put("success", false).put("error", "Accessibility सर्विस चालू नहीं है।");
            }
            byte[] jpeg = grabTurboJpeg(720, 65);
            if (jpeg == null || jpeg.length == 0) {
                return out.put("success", false).put("error", "स्क्रीन देखकर टार्गेट पहचानने के लिए Android 11+ Accessibility या Screen Watch आवश्यक है।");
            }
            int[] dims = acc.getRealScreenSize();
            String nodesSummary = acc.readCompactScreenSummary(42);
            String actClean = (requestedAct == null || requestedAct.isEmpty()) ? "tap" : requestedAct;
            String tgtClean = targetHint == null ? "" : targetHint.trim();
            String gClean = goalHint == null ? "" : goalHint.trim();

            String prompt = "You are J.A.R.V.I.S. Visual Android UI Resolver (0..1000 normalized screen coords).\n"
                    + "Screen: " + dims[0] + "x" + dims[1] + "\n"
                    + "Requested Gesture: " + actClean
                    + (tgtClean.isEmpty() ? "" : (" | Target: \"" + tgtClean + "\""))
                    + (gClean.isEmpty() ? "" : (" | Context Goal: \"" + gClean + "\"")) + "\n"
                    + "UI NODES:\n" + shortStr(nodesSummary, 1400) + "\n\n"
                    + "INSTRUCTIONS:\n"
                    + "- Inspect the screenshot + nodes carefully.\n"
                    + "- Notice unlabeled icons, avatars, bottom tabs (e.g. Profile avatar bottom-right for Instagram/YouTube account switch via tap or long_press), top dropdown chevrons (v), 3-dots (⋮), hamburger (≡), Hindi/English equivalent labels.\n"
                    + "- If user asked 'hold' / 'long_press' with empty target, find the exact UI element on screen they want to long-press given Context Goal & layout.\n"
                    + "- If the requested button/icon is visibly here in 1 action -> return mode='direct' with gesture='tap' or 'long_press', nx/ny (0..1000), durationMs (850 for hold/long_press, 65 for tap), label.\n"
                    + "- If achieving the user's goal needs navigating 2+ screens/menus (e.g. 'switch account' while still on Home feed, or Settings submenu) -> return mode='multi_step' with a clear step-by-step goal string!\n"
                    + "Respond STRICTLY as JSON:\n"
                    + "{\"mode\":\"direct|multi_step|not_found\",\"gesture\":\"tap|long_press\",\"nx\":500,\"ny\":500,\"durationMs\":850,\"label\":\"short name\",\"goal\":\"refined goal\",\"reason\":\"short Hinglish\"}";

            VisionCallResult vr = callVisionModel(jpeg, prompt, true);
            if (!vr.ok || vr.decision == null) {
                return out.put("success", false).put("error", vr.error != null ? vr.error : "विज़न मॉडल उपलब्ध नहीं है।");
            }
            JSONObject dec = vr.decision;
            String mode = dec.optString("mode", "not_found").trim().toLowerCase(Locale.US);
            if ("direct".equals(mode)) {
                double nx = readNorm(dec, "nx", "x");
                double ny = readNorm(dec, "ny", "y");
                if (nx < 0 || ny < 0) {
                    return out.put("success", false).put("error", "स्क्रीन पर सही पोज़िशन नहीं मिली।");
                }
                String gest = dec.optString("gesture", ("hold".equals(actClean) || "long_press".equals(actClean)) ? "long_press" : "tap")
                        .trim().toLowerCase(Locale.US);
                boolean isHold = "long_press".equals(gest) || "hold".equals(gest) || "hold".equals(actClean) || "long_press".equals(actClean);
                int dur = dec.optInt("durationMs", isHold ? 850 : 65);
                String lbl = dec.optString("label", !tgtClean.isEmpty() ? tgtClean : "UI element").trim();
                JSONObject r = acc.performAction(new JSONObject()
                        .put("action", isHold ? "hold" : "tap")
                        .put("normalized", true)
                        .put("nx", nx).put("ny", ny)
                        .put("durationMs", dur)
                        .put("target", lbl));
                if (r.optBoolean("success", false)) {
                    r.put("resolvedVisually", true);
                    r.put("message", "✅ स्क्रीन देखकर \"" + lbl + "\" पर " + (isHold ? "होल्ड (long press)" : "टैप") + " कर दिया!");
                }
                return r;
            }
            if ("multi_step".equals(mode)) {
                String multiGoal = dec.optString("goal", !gClean.isEmpty() ? gClean : tgtClean).trim();
                if (multiGoal.isEmpty()) multiGoal = "Complete " + tgtClean;
                JSONObject ur = startUniversalTask("current", multiGoal, 220);
                ur.put("multiStepStarted", true);
                return ur;
            }
            return out.put("success", false).put("error", dec.optString("reason", "स्क्रीन पर संबंधित विकल्प नहीं दिखा।"));
        } catch (Exception e) {
            try { out.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
            return out;
        }
    }

    private JSONObject launchSession(String gameName, String goal, int maxTurns, int initialDelayMs, boolean universalMode) {
        JSONObject out = new JSONObject();
        try {
            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
            if (acc == null) {
                return out.put("success", false).put("error", "स्क्रीन देखकर काम करने के लिए Accessibility → Jarvis UI & Screen Control चालू करें।");
            }
            if (prefs.getGeminiKey().trim().isEmpty() && !JarvisForegroundService.isBridgeConnected()) {
                return out.put("success", false).put("error", "स्क्रीन-विज़न के लिए ⚙️ Setup में Gemini API Key डालें।");
            }

            stop(null);
            final int mySession = sessionSeq.incrementAndGet();
            final String label = cleanGameLabel(gameName);
            final String cleanGoal = goal == null ? "" : goal.trim();
            final boolean isTurboShooter = !universalMode && isActionOrShooterGame(label + " " + cleanGoal);

            activeGameName = label;
            lastStatus = (universalMode ? "🤖 ऑटोमेशन शुरू: " : (isTurboShooter ? "🔥 Turbo FPS Mode: " : "🎮 शुरू हो रहा है: "))
                    + (label.isEmpty() ? (universalMode ? "Screen Task" : "Active Game") : label);
            playing.set(true);
            tacticalQueue.clear();
            shooterState.reset();

            if (host != null) {
                host.onGameStateChanged(true, label, lastStatus);
                host.onGameLog(lastStatus);
                if (isTurboShooter && (screenStream == null || !screenStream.isStreaming())) {
                    host.onShooterStreamNeeded(label, cleanGoal);
                }
            }

            if (isTurboShooter) {
                workerThread = new Thread(() -> runTurboShooterLoop(mySession, label, cleanGoal, initialDelayMs), "JarvisTurboShooter");
            } else {
                workerThread = new Thread(() -> runLoop(mySession, label, cleanGoal, maxTurns, initialDelayMs, universalMode), "JarvisGameLoop");
            }
            workerThread.start();

            return out.put("success", true).put("message",
                    universalMode
                            ? ("🤖 स्क्रीन देखकर काम कर रहा हूँ: " + cleanGoal)
                            : (isTurboShooter
                                ? ("🔥 Free Fire MAX Turbo मोड चालू! तेज रीफ़्लेक्स + Live Voice कंट्रोल सक्रिय ('fire', 'scope', 'jump', 'gloo', 'reload', 'stop game' बोलें)।")
                                : ("🎮 गेम मोड चालू! स्क्रीन देखकर " + (label.isEmpty() ? "गेम" : label) + " खेल रहा हूँ। रोकने के लिए 'स्टॉप गेम' बोलें या ऊपर STOP दबाएँ।")));
        } catch (Exception e) {
            playing.set(false);
            try { out.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
            return out;
        }
    }

    /**
     * Dual-thread continuous pipelined engine for Free Fire MAX:
     * - Cloud Vision Thread calibrates HUD controls (including medkit/gloo), menus & semantic targets (~360px combat JPEGs)
     * - Reflex Gesture Thread executes <3ms 5-signal aiming + zero-lift continuous joystick chaining + drag-headshot bursts (~11-13Hz!)
     */
    private void runTurboShooterLoop(int mySession, String gameLabel, String goal, int initialDelayMs) {
        long startedAt = System.currentTimeMillis();
        try {
            Thread.sleep(Math.max(350, initialDelayMs));

            // Launch parallel Cloud Vision & Calibration thread
            cloudVisionThread = new Thread(() -> {
                Deque<String> history = new ArrayDeque<>();
                int failStreak = 0;
                int turn = 0;
                while (playing.get() && sessionSeq.get() == mySession && !Thread.currentThread().isInterrupted()) {
                    try {
                        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                        if (acc == null) break;
                        turn++;

                        boolean combatFrame = shooterState.inCombat;
                        byte[] jpeg = grabTurboJpeg(combatFrame ? 360 : 480, combatFrame ? 42 : 52);
                        if (jpeg == null || jpeg.length == 0) {
                            Thread.sleep(140);
                            continue;
                        }
                        if (host != null) host.onFrameCaptured(jpeg);

                        String prompt = buildTurboShooterPrompt(acc, turn, gameLabel, goal, history);
                        VisionCallResult vr = callVisionModel(jpeg, prompt, true);
                        if (!playing.get() || sessionSeq.get() != mySession) break;

                        if (!vr.ok || vr.decision == null) {
                            failStreak++;
                            if (failStreak >= 5) {
                                notifyErrorStop(mySession, vr.error != null ? vr.error : "Shooter Vision बंद हुआ।");
                                break;
                            }
                            Thread.sleep(220);
                            continue;
                        }
                        failStreak = 0;
                        JSONObject dec = vr.decision;

                        String mode = dec.optString("mode", "combat").trim().toLowerCase(Locale.US);
                        String obs = dec.optString("observation", "").trim();
                        String speech = dec.optString("statusSpeech", "").trim();
                        if (dec.optBoolean("gameOver", false)) {
                            if (host != null && !speech.isEmpty()) host.onGameSpeak(speech);
                            stop("✅ मैच समाप्त: " + shortStr(obs, 50));
                            break;
                        }

                        // Calibrate Free Fire MAX HUD button coords dynamically from visible controls
                        JSONObject hud = dec.optJSONObject("hud");
                        if (hud != null) shooterState.updateHudFromJson(hud);

                        boolean inCombat = "combat".equals(mode) || "training".equals(mode);
                        shooterState.inCombat = inCombat;
                        shooterState.lowHpSuggested = dec.optBoolean("lowHp", false);

                        JSONObject enemy = dec.optJSONObject("enemy");
                        if (enemy != null && enemy.optBoolean("seen", false)) {
                            shooterState.aiEnemyNx = clampNorm(enemy.optDouble("nx", 500));
                            shooterState.aiEnemyNy = clampNorm(enemy.optDouble("ny", 460));
                            shooterState.aiEnemySeenAtMs = System.currentTimeMillis();
                        }
                        shooterState.aiFireSuggested = dec.optBoolean("fireNow", false);
                        shooterState.aiScopeSuggested = dec.optBoolean("scopeNow", false);

                        JSONArray actions = dec.optJSONArray("actions");
                        if (!inCombat && actions != null && actions.length() > 0) {
                            shooterState.pendingMenuActions = actions;
                            shooterState.pendingMenuAtMs = System.currentTimeMillis();
                        }

                        if (!obs.isEmpty()) {
                            history.addLast("T" + turn + "(" + mode + "): " + shortStr(obs, 55));
                            while (history.size() > 4) history.removeFirst();
                            JarvisScreenStream st = screenStream;
                            String streamTag = (st != null && st.isStreaming())
                                    ? ("⚡" + Math.max(1, Math.round(st.getCurrentFps())) + "fps")
                                    : "📷A11y";
                            lastStatus = streamTag + " • " + shortStr(!speech.isEmpty() ? speech : obs, 36);
                            if (host != null) {
                                host.onGameStateChanged(true, "Free Fire MAX", lastStatus);
                                host.onGameLog("🔥 [" + mode + "] " + shortStr(obs, 65));
                                long now = System.currentTimeMillis();
                                if (!speech.isEmpty() && (now - shooterState.lastSpeechAtMs) > 4200L) {
                                    shooterState.lastSpeechAtMs = now;
                                    host.onGameSpeak(speech);
                                }
                            }
                        }
                        Thread.sleep(inCombat ? 90L : 240L);
                    } catch (InterruptedException ie) {
                        break;
                    } catch (Throwable ignored) {
                        try { Thread.sleep(200); } catch (InterruptedException ie) { break; }
                    }
                }
            }, "JarvisShooterVision");
            cloudVisionThread.start();

            // Main Continuous Zero-Lift Reflex Thread (~11-13Hz continuous steering + burst headshots)
            int patrolStep = 0;
            double lastDx = 0.0;
            long lastDxAtMs = 0L;
            long lastHealAtMs = 0L;
            long lastShotPulseAtMs = 0L;

            while (playing.get() && sessionSeq.get() == mySession && !Thread.currentThread().isInterrupted()) {
                if (System.currentTimeMillis() - startedAt > MAX_SHOOTER_DURATION_MS) {
                    stop("टाइम लिमिट के बाद Turbo Gaming पॉज़ किया गया।");
                    break;
                }
                JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                if (acc == null) {
                    notifyErrorStop(mySession, "Accessibility बंद होने से गेम रोका गया।");
                    break;
                }

                // 1. Instant Spoken Voice Tactical Override (<15ms!)
                String order = tacticalQueue.poll();
                if (order != null) {
                    executeTacticalVoiceOrder(acc, order);
                    Thread.sleep(25);
                    continue;
                }

                // 2. Non-combat Menu / Lobby / Shop / Dead Screen actions
                if (!shooterState.inCombat) {
                    acc.releaseContinuousSticks();
                    JSONArray menuActs = shooterState.pendingMenuActions;
                    if (menuActs != null && (System.currentTimeMillis() - shooterState.pendingMenuAtMs) < 3000L) {
                        shooterState.pendingMenuActions = null;
                        int count = Math.min(3, menuActs.length());
                        for (int i = 0; i < count && playing.get(); i++) {
                            JSONObject act = menuActs.optJSONObject(i);
                            if (act != null) performNormalizedAction(acc, act);
                            if (i + 1 < count) Thread.sleep(65);
                        }
                    }
                    Thread.sleep(80);
                    continue;
                }

                // 3. Active Combat: 5-Signal Local Frame Analysis (<3ms) + Continuous Multi-Touch
                long now = System.currentTimeMillis();
                JarvisScreenStream stream = screenStream;
                JarvisScreenStream.TargetScan scan = (stream != null && stream.isStreaming())
                        ? stream.analyzeShooterTargetOffset()
                        : null;

                // Auto-Medkit when HP critical and not currently firing point-blank
                if (shooterState.lowHpSuggested && (scan == null || !scan.crosshairLocked) && (now - lastHealAtMs) > 5500L) {
                    lastHealAtMs = now;
                    acc.dispatchFastTap(shooterState.medkitNx, shooterState.medkitNy, 45);
                    shooterState.lowHpSuggested = false;
                    Thread.sleep(40);
                    continue;
                }

                boolean hasLocalTarget = scan != null && scan.found;
                boolean hasRecentAiTarget = (now - shooterState.aiEnemySeenAtMs) < 750L && shooterState.aiEnemyNx >= 0;
                boolean underFire = scan != null && scan.underFire;

                if (hasLocalTarget || hasRecentAiTarget || shooterState.aiFireSuggested) {
                    double dx = hasLocalTarget ? scan.offsetX
                            : (hasRecentAiTarget ? Math.max(-1.0, Math.min(1.0, (shooterState.aiEnemyNx - 500.0) / 360.0)) : 0.0);
                    double dy = hasLocalTarget ? scan.offsetY
                            : (hasRecentAiTarget ? Math.max(-1.0, Math.min(1.0, (shooterState.aiEnemyNy - 460.0) / 360.0)) : 0.0);

                    // Predictive target horizontal lead when enemy moved across consecutive frames
                    double leadDx = dx;
                    if ((now - lastDxAtMs) < 160L) {
                        leadDx = Math.max(-1.0, Math.min(1.0, dx + (dx - lastDx) * 0.35));
                    }
                    lastDx = dx;
                    lastDxAtMs = now;

                    boolean crosshairHot = scan != null && scan.crosshairLocked;
                    boolean aligned = crosshairHot
                            || (scan != null && scan.inCrosshair)
                            || (Math.abs(dx) <= 0.14 && Math.abs(dy) <= 0.18)
                            || shooterState.aiFireSuggested;

                    int strafeSign = ((patrolStep & 1) == 0) ? 1 : -1;
                    double joyEndX = clampNorm(shooterState.joyNx + strafeSign * (underFire ? 78 : 48));
                    double joyEndY = clampNorm(shooterState.joyNy - (underFire ? 56 : 36));

                    if (aligned || Math.abs(dx) <= 0.24) {
                        if (shooterState.aiScopeSuggested) {
                            shooterState.aiScopeSuggested = false;
                            acc.dispatchFastTap(shooterState.scopeNx, shooterState.scopeNy, 38);
                            Thread.sleep(24);
                        }
                        // Alternate upward Drag-Headshot bursts with brief 30ms recoil reset
                        boolean allowDragFire = crosshairHot || (now - lastShotPulseAtMs) >= 115L;
                        if (allowDragFire) {
                            lastShotPulseAtMs = now;
                            double headLift = crosshairHot ? 44.0 : (aligned ? 30.0 : 20.0);
                            double fireEndX = clampNorm(shooterState.fireNx + Math.max(-18.0, Math.min(18.0, leadDx * 42.0)));
                            double fireEndY = clampNorm(shooterState.fireNy - headLift);
                            acc.dispatchDualStickStep(
                                    shooterState.joyNx, shooterState.joyNy, joyEndX, joyEndY, 85L, true,
                                    true, shooterState.fireNx, shooterState.fireNy, fireEndX, fireEndY, 92L);
                        } else {
                            // Continuous micro camera tighten while strafing
                            double flickX = Math.max(-85, Math.min(85, leadDx * 80));
                            double flickY = Math.max(-55, Math.min(55, dy * 55));
                            acc.dispatchDualStickStep(
                                    shooterState.joyNx, shooterState.joyNy, joyEndX, joyEndY, 68L, true,
                                    true, 640, 440, clampNorm(640 + flickX), clampNorm(440 + flickY), 68L);
                        }
                        patrolStep++;
                        continue;
                    }

                    // Enemy off-center: simultaneously hold continuous strafe + rapid predictive camera snap!
                    double flickX = Math.max(-160, Math.min(160, leadDx * 140));
                    double flickY = Math.max(-85, Math.min(85, dy * 78));
                    acc.dispatchDualStickStep(
                            shooterState.joyNx, shooterState.joyNy, joyEndX, joyEndY, 72L, true,
                            true, 640, 440, clampNorm(640 + flickX), clampNorm(440 + flickY), 72L);
                    patrolStep++;
                    continue;
                }

                // 4. Smooth Continuous Patrol / Target Sweep (Zero joystick finger lift!)
                int sweepDir = (patrolStep % 6 < 3) ? 1 : -1;
                double joyEndX = clampNorm(shooterState.joyNx + sweepDir * (underFire ? 65 : 28));
                double joyEndY = clampNorm(shooterState.joyNy - 115);
                double sweepEndX = clampNorm(650 + sweepDir * (underFire ? 135 : 85));
                acc.dispatchDualStickStep(
                        shooterState.joyNx, shooterState.joyNy, joyEndX, joyEndY, 95L, true,
                        true, 650, 440, sweepEndX, 440, 88L);
                patrolStep++;
            }
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            notifyErrorStop(mySession, "Turbo Shooter त्रुटि: " + t.getMessage());
        } finally {
            try {
                JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                if (acc != null) acc.releaseContinuousSticks();
            } catch (Exception ignored) {}
            if (cloudVisionThread != null) {
                try { cloudVisionThread.interrupt(); } catch (Exception ignored) {}
                cloudVisionThread = null;
            }
            if (sessionSeq.get() == mySession && playing.getAndSet(false)) {
                lastStatus = "गेम सेशन समाप्त";
                if (host != null) host.onGameStateChanged(false, activeGameName, lastStatus);
                activeGameName = "";
            }
        }
    }

    private void executeTacticalVoiceOrder(JarvisAccessibilityService acc, String rawOrder) {
        try {
            String low = rawOrder.toLowerCase(Locale.US);
            if (low.contains("head") || low.contains("हेड")) {
                acc.dispatchFastSwipe(shooterState.fireNx, shooterState.fireNy,
                        shooterState.fireNx, clampNorm(shooterState.fireNy - 48), 140);
            } else if (low.contains("fire") || low.contains("shoot") || low.contains("goli") || low.contains("गोली") || low.contains("मार")) {
                acc.dispatchFastSwipe(shooterState.fireNx, shooterState.fireNy,
                        shooterState.fireNx, clampNorm(shooterState.fireNy - 26), 190);
            } else if (low.contains("scope") || low.contains("स्कोप") || low.contains("zoom")) {
                acc.dispatchFastTap(shooterState.scopeNx, shooterState.scopeNy, 42);
            } else if (low.contains("jump") || low.contains("कूद") || low.contains("kood")) {
                acc.dispatchFastTap(shooterState.jumpNx, shooterState.jumpNy, 42);
            } else if (low.contains("crouch") || low.contains("sit") || low.contains("बैठ") || low.contains("baith")) {
                acc.dispatchFastTap(shooterState.crouchNx, shooterState.crouchNy, 42);
            } else if (low.contains("gloo") || low.contains("wall") || low.contains("ग्लू")) {
                // Fast sit-up Gloo Wall combo
                acc.dispatchFastTap(shooterState.crouchNx, shooterState.crouchNy, 36);
                Thread.sleep(35);
                acc.dispatchFastTap(shooterState.glooNx, shooterState.glooNy, 38);
                Thread.sleep(45);
                acc.dispatchFastTap(shooterState.fireNx, shooterState.fireNy, 42);
            } else if (low.contains("medkit") || low.contains("heal") || low.contains("health") || low.contains("हील") || low.contains("मेडकिट")) {
                acc.dispatchFastTap(shooterState.medkitNx, shooterState.medkitNy, 45);
            } else if (low.contains("reload") || low.contains("रीलोड")) {
                acc.dispatchFastTap(shooterState.reloadNx, shooterState.reloadNy, 42);
            } else if (low.contains("loot") || low.contains("उठाओ") || low.contains("uthao")) {
                acc.dispatchFastTap(695, 595, 45);
            } else if (low.contains("sprint") || low.contains("run") || low.contains("भाग") || low.contains("bhag") || low.contains("दौड़")) {
                acc.dispatchFastSwipe(shooterState.joyNx, shooterState.joyNy,
                        shooterState.joyNx, clampNorm(shooterState.joyNy - 220), 210);
            } else if (low.contains("left") || low.contains("बाएँ")) {
                acc.dispatchFastSwipe(650, 440, 410, 440, 75);
            } else if (low.contains("right") || low.contains("दाएँ")) {
                acc.dispatchFastSwipe(650, 440, 890, 440, 75);
            } else if (low.contains("180") || low.contains("peeche") || low.contains("पीछे")) {
                acc.dispatchFastSwipe(680, 440, 320, 440, 95);
            }
        } catch (Exception ignored) {}
    }

    private byte[] grabTurboJpeg(int maxDim, int quality) {
        JarvisScreenStream stream = screenStream;
        if (stream != null && stream.isStreaming()) {
            byte[] b = stream.grabFastJpeg(maxDim, quality);
            if (b != null && b.length > 0) return b;
        }
        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
        if (acc != null) {
            JarvisAccessibilityService.ScreenShotData shot = acc.captureScreenshotJpeg(maxDim, quality);
            if (shot.success && shot.jpegBytes != null) return shot.jpegBytes;
        }
        return null;
    }

    private String buildTurboShooterPrompt(
            JarvisAccessibilityService acc,
            int turn,
            String gameLabel,
            String goal,
            Deque<String> history) {
        int[] dims = acc.getRealScreenSize();
        StringBuilder hist = new StringBuilder();
        for (String h : history) hist.append("\n- ").append(h);
        return "You are Free Fire MAX Turbo Vision Calibrator (0..1000 normalized screen coordinates).\n"
                + "Display: " + dims[0] + "x" + dims[1] + " | Turn #" + turn + (goal.isEmpty() ? "" : (" | Goal: " + goal)) + "\n"
                + (hist.length() > 0 ? ("Recent:" + hist + "\n") : "")
                + "Analyze the frame FAST:\n"
                + "1) Set mode: 'menu' (lobby/mode select/gun shop/popup/claim), 'combat' (live 3D arena/training ground), 'dead' (knocked/revive/back), or 'gameover'.\n"
                + "2) Report visible HUD button centers in 0..1000 inside hud:{fire:[nx,ny],joy:[nx,ny],scope:[nx,ny],jump:[nx,ny],crouch:[nx,ny],gloo:[nx,ny],reload:[nx,ny],medkit:[nx,ny]}.\n"
                + "3) In 'combat': if ANY enemy player/training dummy is visible, set enemy:{seen:true,nx:..,ny:..} and fireNow:true if near center crosshair; set lowHp:true if HP bar critically low.\n"
                + "4) In 'menu'/'dead': output exact tap actions inside actions:[{\"type\":\"tap\",\"nx\":..,\"ny\":..}] to enter Training/BR/buy guns/Start/Confirm quickly.\n"
                + "Respond STRICTLY as compact JSON:\n"
                + "{\"mode\":\"menu|combat|dead|gameover\",\"observation\":\"short\",\"statusSpeech\":\"3-5 word Hinglish or empty\",\"gameOver\":false,\"lowHp\":false,"
                + "\"hud\":{\"fire\":[855,695],\"joy\":[165,725],\"scope\":[930,485],\"jump\":[935,615],\"crouch\":[885,845],\"gloo\":[775,835],\"reload\":[835,195],\"medkit\":[310,815]},"
                + "\"enemy\":{\"seen\":false,\"nx\":500,\"ny\":460},\"fireNow\":false,\"scopeNow\":false,\"actions\":[]}";
    }

    private void runLoop(int mySession, String gameLabel, String goal, int maxTurns, int initialDelayMs, boolean universalMode) {
        Deque<String> history = new ArrayDeque<>();
        String lastHash = "";
        int sameFrameStreak = 0;
        long lastSpokenAt = 0L;
        String lastSpokenText = "";

        try {
            Thread.sleep(universalMode ? Math.min(750L, Math.max(150L, initialDelayMs)) : initialDelayMs);
            for (int turn = 1; turn <= maxTurns; turn++) {
                if (!playing.get() || sessionSeq.get() != mySession || Thread.currentThread().isInterrupted()) break;

                JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                if (acc == null) {
                    notifyErrorStop(mySession, "Accessibility बंद हो गई, एक्शन रोका गया।");
                    break;
                }

                TurnOutcome res = executeOneVisionTurn(acc, turn, gameLabel, goal, history, sameFrameStreak, lastHash, universalMode);
                if (!playing.get() || sessionSeq.get() != mySession) break;

                if (!res.ok) {
                    notifyErrorStop(mySession, res.error != null ? res.error : "Vision API असफल।");
                    break;
                }

                if (!res.detectedGame.isEmpty()) {
                    activeGameName = res.detectedGame;
                }

                boolean hashSame = !res.frameHash.isEmpty() && res.frameHash.equals(lastHash);
                if (hashSame && !res.waitRequested) {
                    sameFrameStreak++;
                } else if (!hashSame) {
                    sameFrameStreak = 0;
                }
                lastHash = res.frameHash;

                if (sameFrameStreak >= (universalMode ? 12 : 8)) {
                    notifyErrorStop(mySession, universalMode
                            ? "स्क्रीन पर आगे कोई बदलाव नहीं दिखा—टास्क पॉज़ किया गया।"
                            : "स्क्रीन पर काफी देर से बदलाव नहीं दिखा—गेम पॉज़ किया गया।");
                    break;
                }
                if (universalMode && sameFrameStreak == 3) {
                    try {
                        acc.performAction(new JSONObject().put("action", "swipe").put("direction", "up").put("durationMs", 280));
                        Thread.sleep(240);
                    } catch (Exception ignored) {}
                }

                String summaryLine = "T" + turn + ": " + shortStr(res.observation, 65) + " -> " + shortStr(res.actionSummary, 45);
                history.addLast(summaryLine);
                while (history.size() > 5) history.removeFirst();

                String uiStatus = "Turn " + turn + ": " + shortStr(!res.speech.isEmpty() ? res.speech : res.observation, 42);
                lastStatus = uiStatus;
                if (host != null) {
                    host.onGameStateChanged(true, activeGameName, uiStatus);
                    host.onGameLog("🎮 " + summaryLine);
                    long now = System.currentTimeMillis();
                    if (!res.speech.isEmpty() && !res.speech.equals(lastSpokenText) && (now - lastSpokenAt) > 3800L) {
                        lastSpokenAt = now;
                        lastSpokenText = res.speech;
                        host.onGameSpeak(res.speech);
                    }
                }

                if (res.gameOver) {
                    if (host != null && !res.speech.isEmpty()) host.onGameSpeak(res.speech);
                    stop((universalMode ? "✅ काम पूरा: " : "गेम राउंड पूरा हुआ: ") + shortStr(res.observation, 50));
                    break;
                }

                long minSleep = isActionOrShooterGame(activeGameName + " " + gameLabel) ? 90L : (universalMode ? 140L : 260L);
                long sleepMs = Math.max(minSleep, Math.min(universalMode ? 900L : 2000L, res.waitMs));
                Thread.sleep(sleepMs);
            }
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            notifyErrorStop(mySession, "गेम लूप त्रुटि: " + t.getMessage());
        } finally {
            if (sessionSeq.get() == mySession && playing.getAndSet(false)) {
                lastStatus = "गेम सेशन समाप्त";
                if (host != null) host.onGameStateChanged(false, activeGameName, lastStatus);
                activeGameName = "";
            }
        }
    }

    private void notifyErrorStop(int mySession, String msg) {
        if (sessionSeq.get() != mySession) return;
        playing.set(false);
        lastStatus = msg;
        if (host != null) {
            host.onGameStateChanged(false, activeGameName, msg);
            host.onGameLog("⚠️ " + msg);
            host.onGameSpeak(msg);
        }
        activeGameName = "";
    }

    private TurnOutcome executeOneVisionTurn(
            JarvisAccessibilityService acc,
            int turn,
            String gameLabel,
            String goal,
            Deque<String> history,
            int sameFrameStreak,
            String prevHash,
            boolean universalMode) {
        TurnOutcome out = new TurnOutcome();

        boolean actionFast = !universalMode && isActionOrShooterGame(gameLabel);
        int shotDim = actionFast ? 480 : 680;
        int shotQual = actionFast ? 52 : 64;
        byte[] fastBytes = (screenStream != null && screenStream.isStreaming())
                ? screenStream.grabFastJpeg(shotDim, shotQual)
                : null;

        JarvisAccessibilityService.ScreenShotData shot;
        if (fastBytes != null && fastBytes.length > 0) {
            shot = null;
        } else {
            shot = acc.captureScreenshotJpeg(shotDim, shotQual);
            if (!shot.success || shot.jpegBytes == null || shot.jpegBytes.length == 0) {
                out.ok = false;
                out.error = shot.error != null && !shot.error.isEmpty() ? shot.error : "स्क्रीनशॉट नहीं लिया जा सका।";
                return out;
            }
            fastBytes = shot.jpegBytes;
        }

        int[] realDims = acc.getRealScreenSize();
        int sW = shot != null ? shot.screenWidth : realDims[0];
        int sH = shot != null ? shot.screenHeight : realDims[1];

        out.frameHash = md5Hex(fastBytes);
        if (host != null) host.onFrameCaptured(fastBytes);

        String a11yHint = actionFast ? "3D Game Canvas" : acc.readCompactScreenSummary(universalMode ? 34 : 10);
        String prompt = buildVisionPrompt(sW, sH, a11yHint, turn, gameLabel, goal, history, sameFrameStreak, universalMode);

        VisionCallResult vr = callVisionModel(fastBytes, prompt, true);
        if (!vr.ok || vr.decision == null) {
            out.ok = false;
            out.error = vr.error != null ? vr.error : "AI से अगली चाल नहीं मिल पाई।";
            return out;
        }

        JSONObject dec = vr.decision;
        out.detectedGame = dec.optString("game", gameLabel).trim();
        out.observation = dec.optString("observation", "Screen checked").trim();
        out.speech = dec.optString("statusSpeech", "").trim();
        out.waitRequested = dec.optBoolean("wait", false);
        out.waitMs = dec.optLong("waitMs", out.waitRequested ? 1050L : 750L);
        out.gameOver = dec.optBoolean("gameOver", false);

        StringBuilder actLog = new StringBuilder();
        JSONArray actions = dec.optJSONArray("actions");
        if (!out.waitRequested && actions != null && actions.length() > 0) {
            int limit = Math.min(4, actions.length());
            for (int i = 0; i < limit; i++) {
                JSONObject act = actions.optJSONObject(i);
                if (act == null) continue;
                String desc = performNormalizedAction(acc, act);
                if (actLog.length() > 0) actLog.append("; ");
                actLog.append(desc);
                out.actionsExecuted++;
                if (i + 1 < limit) {
                    try { Thread.sleep(actionFast ? 65 : 140); } catch (InterruptedException e) { break; }
                }
            }
        } else {
            actLog.append(out.waitRequested ? "wait" : "no-op");
        }

        out.actionSummary = actLog.toString();
        out.ok = true;
        return out;
    }

    private String performNormalizedAction(JarvisAccessibilityService acc, JSONObject act) {
        try {
            String type = act.optString("type", "tap").trim().toLowerCase(Locale.US);
            if ("wait".equals(type)) {
                long ms = Math.max(80, Math.min(2000, act.optLong("durationMs", act.optLong("waitMs", 350))));
                Thread.sleep(ms);
                return "wait(" + ms + "ms)";
            }
            if ("back".equals(type) || "home".equals(type)) {
                acc.performAction(new JSONObject().put("action", "global_action").put("globalAction", type));
                return type;
            }

            JSONObject req = new JSONObject();
            req.put("normalized", true);

            if ("type_text".equals(type) || "type".equals(type) || "search_on_screen".equals(type)) {
                JSONObject uiReq = new JSONObject()
                        .put("action", "search_on_screen".equals(type) ? "search_on_screen" : "type_text")
                        .put("text", act.optString("text", ""))
                        .put("targetText", act.optString("target", ""))
                        .put("submit", act.optBoolean("submit", "search_on_screen".equals(type)));
                JSONObject r = acc.performAction(uiReq);
                return (r.optBoolean("success") ? "type(" : "typeFail(") + shortStr(act.optString("text", ""), 20) + ")";
            }

            if ("multi_touch".equals(type) || "simultaneous".equals(type)) {
                JSONArray strokes = act.optJSONArray("strokes");
                if (strokes != null && strokes.length() > 0) {
                    JSONObject mt = new JSONObject().put("action", "multi_touch").put("strokes", strokes);
                    JSONObject r = acc.performAction(mt);
                    return (r.optBoolean("success") ? "multiTouch(" : "multiTouchFail(") + strokes.length() + ")";
                }
            }

            if ("double_tap".equals(type)) {
                double nx = readNorm(act, "nx", "x");
                double ny = readNorm(act, "ny", "y");
                req.put("action", "tap").put("nx", nx).put("ny", ny).put("durationMs", 45);
                acc.performAction(req);
                Thread.sleep(70);
                acc.performAction(req);
                return "2xTap(" + Math.round(nx) + "," + Math.round(ny) + ")";
            }

            if ("drag".equals(type)) {
                double nx1 = readNorm(act, "nx", "x");
                double ny1 = readNorm(act, "ny", "y");
                double nx2 = readNorm(act, "nx2", "x2");
                double ny2 = readNorm(act, "ny2", "y2");
                req.put("action", "drag")
                        .put("nx", nx1).put("ny", ny1)
                        .put("nx2", nx2).put("ny2", ny2)
                        .put("durationMs", act.optInt("durationMs", 160));
                JSONObject r = acc.performAction(req);
                return (r.optBoolean("success") ? "drag(" : "dragFail(") + Math.round(nx1) + "," + Math.round(ny1) + "->" + Math.round(nx2) + "," + Math.round(ny2) + ")";
            }

            if ("swipe".equals(type)) {
                String dir = act.optString("direction", "").trim().toLowerCase(Locale.US);
                req.put("action", "swipe").put("durationMs", act.optInt("durationMs", 280));
                if (!dir.isEmpty()) {
                    req.put("direction", dir);
                } else {
                    req.put("nx", readNorm(act, "nx", "x"))
                       .put("ny", readNorm(act, "ny", "y"))
                       .put("nx2", readNorm(act, "nx2", "x2"))
                       .put("ny2", readNorm(act, "ny2", "y2"));
                }
                JSONObject r = acc.performAction(req);
                return (r.optBoolean("success") ? "swipe(" : "swipeFail(") + (!dir.isEmpty() ? dir : "coords") + ")";
            }

            if ("hold".equals(type) || "long_press".equals(type)) {
                double nx = readNorm(act, "nx", "x");
                double ny = readNorm(act, "ny", "y");
                String tgt = act.optString("target", "").trim();
                int dur = act.optInt("durationMs", 850);
                JSONObject r = null;
                if (!tgt.isEmpty() && (nx < 0 || ny < 0)) {
                    r = acc.performAction(new JSONObject().put("action", "hold").put("text", tgt).put("durationMs", dur));
                } else if (!tgt.isEmpty()) {
                    JSONObject lr = acc.performAction(new JSONObject().put("action", "hold").put("text", tgt).put("durationMs", dur));
                    if (lr != null && lr.optBoolean("success", false)) {
                        r = lr;
                    } else {
                        req.put("action", "hold").put("nx", nx).put("ny", ny).put("durationMs", dur);
                        r = acc.performAction(req);
                    }
                } else if (nx >= 0 && ny >= 0) {
                    req.put("action", "hold").put("nx", nx).put("ny", ny).put("durationMs", dur);
                    r = acc.performAction(req);
                } else {
                    return "holdFail(no-target)";
                }
                return (r != null && r.optBoolean("success") ? "hold(" : "holdFail(")
                        + (!tgt.isEmpty() ? tgt : (Math.round(nx) + "," + Math.round(ny))) + ")";
            }

            // Default: tap — if target label given & looks non-numeric, try smart label node match or coordinates
            double nx = readNorm(act, "nx", "x");
            double ny = readNorm(act, "ny", "y");
            String tgt = act.optString("target", "").trim();
            req.put("action", "tap");
            JSONObject r = null;
            if (!tgt.isEmpty() && (nx < 0 || ny < 0)) {
                req.put("text", tgt);
                r = acc.performAction(req);
            } else if (!tgt.isEmpty()) {
                JSONObject labelTry = new JSONObject().put("action", "tap").put("text", tgt);
                JSONObject lr = acc.performAction(labelTry);
                if (lr != null && lr.optBoolean("success", false)) {
                    r = lr;
                } else {
                    req.put("nx", nx).put("ny", ny).put("durationMs", act.optInt("durationMs", 65));
                    r = acc.performAction(req);
                }
            } else if (nx >= 0 && ny >= 0) {
                req.put("nx", nx).put("ny", ny).put("durationMs", act.optInt("durationMs", 65));
                r = acc.performAction(req);
            } else {
                return "tapFail(no-target)";
            }
            return (r != null && r.optBoolean("success") ? "tap(" : "tapFail(") + (!tgt.isEmpty() ? tgt : (Math.round(nx) + "," + Math.round(ny))) + ")";
        } catch (Exception e) {
            return "err:" + e.getMessage();
        }
    }

    private static double readNorm(JSONObject obj, String k1, String k2) {
        if (obj.has(k1)) return obj.optDouble(k1, -1);
        if (obj.has(k2)) return obj.optDouble(k2, -1);
        return -1;
    }

    private static double clampNorm(double v) {
        return Math.max(5.0, Math.min(995.0, v));
    }

    private String buildVisionPrompt(
            int screenW,
            int screenH,
            String a11yHint,
            int turn,
            String gameLabel,
            String goal,
            Deque<String> history,
            int sameFrameStreak,
            boolean universalMode) {
        StringBuilder hist = new StringBuilder();
        for (String h : history) hist.append("\n- ").append(h);
        String orient = screenW > screenH ? "landscape" : "portrait";
        if (universalMode) {
            return "You are J.A.R.V.I.S. Universal Android Screen Operator.\n"
                    + "User Goal: " + goal + (gameLabel.isEmpty() ? "" : (" | Target App: " + gameLabel)) + "\n"
                    + "Turn #" + turn + " | Display: " + screenW + "x" + screenH + " (" + orient + ")\n"
                    + "Inspect BOTH the screenshot and Accessibility nodes below. Use smart cross-app Android UI intuition:\n"
                    + "- ACCOUNT SWITCHING & MULTI-STEP DM FLOW across apps:\n"
                    + "  • Instagram Account Switch: hold/long_press bottom-right Profile/Avatar tab (~850ms) OR tap Profile tab -> tap top-left '@username v' dropdown -> tap desired target account!\n"
                    + "  • Instagram DM / Messaging: go to Home or top-right Messenger/Paper-plane icon -> tap Search bar -> search recipient name/handle -> tap exact matching person -> tap 'Message...' input -> type_text(text=..., submit=false) -> tap visible Send button -> verify sent message bubble appears BEFORE setting gameOver=true!\n"
                    + "  • YouTube -> 'You'/Profile tab -> 'Switch account'. Google/Gmail -> top-right avatar -> pick account.\n"
                    + "- MENUS, HIDDEN LISTS & SPEED: Execute 1 to 3 obvious consecutive actions in \"actions\"[] in a single turn whenever targets are already clear on screen (avoid unnecessary slow single-step loops!). Never set \"gameOver\": true until EVERY part of the user's goal (e.g. account switched AND message actually sent) is visibly completed on screen.\n"
                    + (sameFrameStreak >= 2 ? "\nWARNING: Screen did not change. Try a different coordinate/gesture (e.g. long_press vs tap, bottom tab vs top menu), scroll up/down, or press back.\n" : "")
                    + (hist.length() > 0 ? ("\nRECENT STEPS:" + hist) : "")
                    + "\nVISIBLE ACCESSIBILITY NODES:\n" + shortStr(a11yHint, 1100) + "\n\n"
                    + "Respond STRICTLY with JSON:\n"
                    + "{\n"
                    + "  \"game\": \"string\",\n"
                    + "  \"observation\": \"what is currently on screen\",\n"
                    + "  \"wait\": false,\n"
                    + "  \"waitMs\": 750,\n"
                    + "  \"gameOver\": false,\n"
                    + "  \"statusSpeech\": \"concise Hinglish update if task completed or important step, else empty\",\n"
                    + "  \"actions\": [{\"type\": \"tap|long_press|hold|type_text|search_on_screen|drag|swipe|back|wait\", \"nx\": 500, \"ny\": 500, \"durationMs\": 850, \"text\": \"\", \"target\": \"\", \"submit\": true, \"direction\": \"up|down\"}]\n"
                    + "}";
        }
        boolean shooterHint = isActionOrShooterGame(gameLabel + " " + goal) || "landscape".equals(orient);

        return "You are J.A.R.V.I.S. AI Game Player playing an Android phone game in real time.\n"
                + "Target game: " + (gameLabel.isEmpty() ? "Detect from screen" : gameLabel)
                + (goal.isEmpty() ? "" : (" | Goal: " + goal)) + "\n"
                + "Turn #" + turn + " | Display: " + screenW + "x" + screenH + " (" + orient + ")\n"
                + "COORDINATE SYSTEM (0..1000): nx=0 left..1000 right, ny=0 top..1000 bottom.\n\n"
                + "STRATEGY:\n"
                + "- Ludo: tap highlighted dice or smartest token. Opponent turn -> wait:true.\n"
                + "- Chess: calculate tactical move -> 2 taps source square then destination square.\n"
                + "- 2048: keep biggest tile in corner -> swipe up/down/left/right.\n"
                + "- Candy Crush: drag best match-3/4/5.\n"
                + (shooterHint
                    ? ("- 3D SHOOTER / FREE FIRE MAX: Use fast multi_touch (left joystick + upward drag-headshot fire) or aim drag.\n")
                    : "")
                + "- Menus/Popups: Tap Play/Start/Continue/Next/Claim/Skip/Close(X).\n"
                + (sameFrameStreak >= 2
                    ? ("\nALERT: Unchanged last " + sameFrameStreak + " turns! Pick DIFFERENT coordinates or wait:true.\n")
                    : "")
                + (hist.length() > 0 ? ("\nRECENT:" + hist) : "")
                + (a11yHint.isEmpty() ? "" : ("\nNODES:\n" + shortStr(a11yHint, 450))) + "\n\n"
                + "Respond STRICTLY with JSON:\n"
                + "{\n"
                + "  \"game\": \"string\",\n"
                + "  \"observation\": \"short state\",\n"
                + "  \"wait\": false,\n"
                + "  \"waitMs\": " + (shooterHint ? "220" : "750") + ",\n"
                + "  \"gameOver\": false,\n"
                + "  \"statusSpeech\": \"short exciting 4-8 word Hinglish phrase when move matters, else empty\",\n"
                + "  \"actions\": [{\"type\": \"tap|double_tap|drag|swipe|hold|multi_touch|back|wait\", \"nx\": 500, \"ny\": 500, \"nx2\": 600, \"ny2\": 500, \"direction\": \"up\", \"durationMs\": 160}]\n"
                + "}";
    }

    public static boolean isActionOrShooterGame(String name) {
        if (name == null) return false;
        String low = name.toLowerCase(Locale.US);
        return low.contains("free fire") || low.contains("freefire") || low.contains("ff max")
                || low.contains("bgmi") || low.contains("pubg") || low.contains("cod")
                || low.contains("shooter") || low.contains("training") || low.contains("clash squad")
                || low.contains("lone wolf") || low.contains("subway") || low.contains("temple")
                || low.contains("hill climb") || low.contains("racing");
    }

    private VisionCallResult callVisionModel(byte[] jpegBytes, String prompt, boolean preferZeroThinkingFast) {
        java.util.List<String> keys = prefs.getGeminiKeyPool();
        String b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP);

        if (!keys.isEmpty()) {
            List<String> models = Arrays.asList(
                    cachedFastVisionModel,
                    "gemini-2.5-flash-lite",
                    "gemini-2.5-flash",
                    prefs.getGeminiModel(),
                    "gemini-2.0-flash"
            );
            String lastErr = "Gemini Vision call failed";
            for (String key : keys) {
                String tested = "";
                for (String m : models) {
                    if (m == null || m.trim().isEmpty()) continue;
                    String model = m.trim();
                    if (tested.contains("|" + model + "|")) continue;
                    tested += "|" + model + "|";

                    VisionCallResult res = callGeminiVisionOnce(key, model, b64, prompt, preferZeroThinkingFast);
                    if (res.ok) {
                        cachedFastVisionModel = model;
                        return res;
                    }
                    lastErr = res.error;
                    String low = lastErr == null ? "" : lastErr.toLowerCase(Locale.US);
                    if (low.contains("429") || low.contains("quota") || low.contains("resource_exhausted") || low.contains("expired") || low.contains("invalid")) {
                        break; // Move cleanly to backup account key
                    }
                    if (!low.contains("404") && !low.contains("not found") && !low.contains("unsupported") && !low.contains("400")) {
                        break;
                    }
                }
            }
            if (!JarvisForegroundService.isBridgeConnected()) {
                return VisionCallResult.fail(lastErr);
            }
        }

        // Termux jarvis-core Vision endpoint fallback
        try {
            JSONObject payload = new JSONObject()
                    .put("imageBase64", b64)
                    .put("mimeType", "image/jpeg")
                    .put("prompt", prompt);
            HttpJson.Resp tr = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/vision/decide", null, payload.toString(), 18000);
            if (tr.ok && tr.body != null) {
                JSONObject tj = new JSONObject(tr.body);
                if (tj.optBoolean("success", false)) {
                    JSONObject dec = tj.optJSONObject("decision");
                    if (dec != null) return VisionCallResult.ok(dec);
                    String raw = tj.optString("raw", "");
                    JSONObject parsed = extractJsonObject(raw);
                    if (parsed != null) return VisionCallResult.ok(parsed);
                }
                return VisionCallResult.fail(tj.optString("error", "Termux Vision error"));
            }
            return VisionCallResult.fail("Vision HTTP error: " + tr.error);
        } catch (Exception e) {
            return VisionCallResult.fail("Vision unavailable: " + e.getMessage());
        }
    }

    private VisionCallResult callGeminiVisionOnce(String key, String model, String b64, String prompt, boolean zeroThinking) {
        try {
            JSONObject partImg = new JSONObject().put("inlineData",
                    new JSONObject().put("mimeType", "image/jpeg").put("data", b64));
            JSONObject partTxt = new JSONObject().put("text", prompt);
            JSONObject genCfg = new JSONObject()
                    .put("temperature", 0.15)
                    .put("maxOutputTokens", 360)
                    .put("responseMimeType", "application/json");
            if (zeroThinking && model.contains("2.5")) {
                genCfg.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
            }
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject()
                            .put("role", "user")
                            .put("parts", new JSONArray().put(partImg).put(partTxt))))
                    .put("generationConfig", genCfg);

            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key=" + key;
            HttpJson.Resp r = HttpJson.postJson(url, null, body.toString(), 11000);
            if (!r.ok || r.body == null) {
                return VisionCallResult.fail("Gemini (" + model + ") HTTP " + r.code + ": " + shortStr(r.error != null ? r.error : r.body, 140));
            }
            JSONObject root = new JSONObject(r.body);
            String txt = root.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text");
            JSONObject parsed = extractJsonObject(txt);
            if (parsed == null) {
                return VisionCallResult.fail("Invalid JSON from Vision model");
            }
            return VisionCallResult.ok(parsed);
        } catch (Exception e) {
            return VisionCallResult.fail(e.getMessage());
        }
    }

    public static JSONObject extractJsonObject(String raw) {
        if (raw == null) return null;
        String clean = raw.trim()
                .replaceAll("^```(?:json)?\\s*", "")
                .replaceAll("\\s*```$", "")
                .trim();
        int first = clean.indexOf('{');
        int last = clean.lastIndexOf('}');
        if (first < 0 || last <= first) return null;
        try {
            return new JSONObject(clean.substring(first, last + 1));
        } catch (Exception ignored) {
            return null;
        }
    }

    public static JSONObject parseGameIntent(String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) return null;
        String norm = prompt
                .replace("लूडो", "ludo")
                .replace("शतरंज", "chess")
                .replace("कैंडी क्रश", "candy crush")
                .replace("कैरम", "carrom")
                .replace("तीन पत्ती", "teen patti")
                .replace("फ्री फायर मैक्स", "free fire max")
                .replace("फ्री फायर", "free fire")
                .replace("फ्रीफायर", "free fire")
                .replace("सबवे", "subway");
        String low = norm.toLowerCase(Locale.US);

        if (low.contains("stop game") || low.contains("game band") || low.contains("game roko")
                || low.contains("गेम बंद") || low.contains("गेम रोक") || low.contains("खेलना बंद")) {
            try { return new JSONObject().put("action", "stop_play"); } catch (Exception ignored) {}
        }

        boolean mentionsGame = low.contains("game") || low.contains("गेम")
                || low.contains("ludo") || low.contains("chess")
                || low.contains("candy crush") || low.contains("carrom")
                || low.contains("2048") || low.contains("subway") || low.contains("temple run")
                || low.contains("teen patti") || low.contains("uno") || low.contains("solitaire")
                || low.contains("hill climb") || low.contains("cricket") || low.contains("snake")
                || low.contains("free fire max") || low.contains("free fire") || low.contains("freefire")
                || low.contains("ff max") || low.contains("bgmi") || low.contains("pubg")
                || low.contains("cod") || low.contains("training ground");
        boolean mentionsPlay = low.contains("khel") || low.contains("खेल")
                || low.contains("play") || low.contains("chal") || low.contains("चाल")
                || low.contains("move") || low.contains("start") || low.contains("tez")
                || low.contains("tezi") || low.contains("तेज");
        if (!mentionsGame || !mentionsPlay) return null;

        boolean singleMove = low.contains("ek chaal") || low.contains("एक चाल")
                || low.contains("next move") || low.contains("madad") || low.contains("मदद");

        String game = "";
        String[] known = {"free fire max", "ff max", "free fire", "freefire", "ludo king", "ludo", "chess", "candy crush",
                "carrom", "2048", "subway surfers", "temple run", "teen patti", "uno",
                "solitaire", "hill climb", "cricket", "bgmi", "pubg"};
        for (String k : known) {
            if (low.contains(k)) {
                game = ("ff max".equals(k)) ? "free fire max" : ("freefire".equals(k) ? "free fire" : k);
                break;
            }
        }
        if (game.isEmpty()) {
            String cleaned = norm.replaceAll("(?i)(bhai|bro|jarvis|जार्विस|plz|please|ye|this|the|wala|wali|ko|par|pe|mein|me|ek|chaal|एक|चाल|chal|next|move|madad|मदद|training|बॉट|bot|karo|kar|करो|khel|khelo|खेलो|खेल|khelwa|खेलवा|play|start|chalao|चलाओ|open|launch|खोलो|game|गेम|gaming)", " ")
                    .replaceAll("\\s+", " ").trim();
            if (cleaned.length() >= 2 && cleaned.length() <= 28) game = cleaned;
        }
        try {
            return new JSONObject()
                    .put("action", singleMove ? "play_one_move" : "start_play")
                    .put("game", game)
                    .put("goal", prompt.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String cleanGameLabel(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("(?i)(khelo|khel|play|game|start|chalao|ye|this|the|please|bro|bhai|जार्विस|jarvis|गेम|खेलो|खेल)", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private static String md5Hex(byte[] data) {
        try {
            byte[] dig = MessageDigest.getInstance("MD5").digest(data);
            StringBuilder sb = new StringBuilder(dig.length * 2);
            for (byte b : dig) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(Arrays.hashCode(data));
        }
    }

    private static String shortStr(String s, int max) {
        if (s == null) return "";
        String clean = s.replace('\n', ' ').trim();
        return clean.length() > max ? clean.substring(0, max) + "..." : clean;
    }

    private static class ShooterState {
        volatile boolean inCombat = false;
        volatile double fireNx = 855, fireNy = 695;
        volatile double joyNx = 165, joyNy = 725;
        volatile double scopeNx = 930, scopeNy = 485;
        volatile double jumpNx = 935, jumpNy = 615;
        volatile double crouchNx = 885, crouchNy = 845;
        volatile double glooNx = 775, glooNy = 835;
        volatile double reloadNx = 835, reloadNy = 195;
        volatile double medkitNx = 310, medkitNy = 815;

        volatile double aiEnemyNx = -1, aiEnemyNy = -1;
        volatile long aiEnemySeenAtMs = 0L;
        volatile boolean aiFireSuggested = false;
        volatile boolean aiScopeSuggested = false;
        volatile boolean lowHpSuggested = false;
        volatile JSONArray pendingMenuActions = null;
        volatile long pendingMenuAtMs = 0L;
        volatile long lastSpeechAtMs = 0L;

        void reset() {
            inCombat = false;
            aiEnemyNx = -1;
            aiEnemyNy = -1;
            aiEnemySeenAtMs = 0L;
            aiFireSuggested = false;
            aiScopeSuggested = false;
            lowHpSuggested = false;
            pendingMenuActions = null;
            pendingMenuAtMs = 0L;
        }

        void updateHudFromJson(JSONObject hud) {
            if (hud == null) return;
            double[] f = pair(hud.optJSONArray("fire"));
            if (f != null) { fireNx = f[0]; fireNy = f[1]; }
            double[] j = pair(hud.optJSONArray("joy"));
            if (j != null) { joyNx = j[0]; joyNy = j[1]; }
            double[] sc = pair(hud.optJSONArray("scope"));
            if (sc != null) { scopeNx = sc[0]; scopeNy = sc[1]; }
            double[] jp = pair(hud.optJSONArray("jump"));
            if (jp != null) { jumpNx = jp[0]; jumpNy = jp[1]; }
            double[] cr = pair(hud.optJSONArray("crouch"));
            if (cr != null) { crouchNx = cr[0]; crouchNy = cr[1]; }
            double[] gl = pair(hud.optJSONArray("gloo"));
            if (gl != null) { glooNx = gl[0]; glooNy = gl[1]; }
            double[] rl = pair(hud.optJSONArray("reload"));
            if (rl != null) { reloadNx = rl[0]; reloadNy = rl[1]; }
            double[] mk = pair(hud.optJSONArray("medkit"));
            if (mk != null) { medkitNx = mk[0]; medkitNy = mk[1]; }
        }

        private static double[] pair(JSONArray arr) {
            if (arr == null || arr.length() < 2) return null;
            double x = arr.optDouble(0, -1), y = arr.optDouble(1, -1);
            if (x <= 0 || y <= 0 || x >= 1000 || y >= 1000) return null;
            return new double[]{x, y};
        }
    }

    private static class TurnOutcome {
        boolean ok;
        String error = "";
        String detectedGame = "";
        String observation = "";
        String actionSummary = "";
        String speech = "";
        String frameHash = "";
        boolean waitRequested;
        boolean gameOver;
        long waitMs = 750;
        int actionsExecuted;
    }

    private static class VisionCallResult {
        final boolean ok;
        final String error;
        final JSONObject decision;

        private VisionCallResult(boolean ok, String error, JSONObject decision) {
            this.ok = ok;
            this.error = error;
            this.decision = decision;
        }

        static VisionCallResult ok(JSONObject d) { return new VisionCallResult(true, "", d); }
        static VisionCallResult fail(String e) { return new VisionCallResult(false, e == null ? "Vision error" : e, null); }
    }
}
