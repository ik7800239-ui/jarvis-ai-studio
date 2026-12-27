package com.auto2d.studio;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;

public class StudioWebBridge {

    public static final String SHA1_FINGERPRINT = "B2:FA:15:6A:6A:1A:A3:C0:ED:D4:42:93:3D:85:4D:D3:D7:7D:FD:72";

    private final MainActivity act;
    private final StudioPrefs prefs;
    private StoryScript currentScript;
    private volatile boolean coreHttpOnlineCached = false;
    private volatile long lastCoreProbeAtMs = 0L;
    private static volatile java.lang.ref.WeakReference<MainActivity> activeUiRef = new java.lang.ref.WeakReference<>(null);

    public StudioWebBridge(MainActivity act, StudioPrefs prefs) {
        this.act = act;
        this.prefs = prefs;
        activeUiRef = new java.lang.ref.WeakReference<>(act);
        this.currentScript = StoryScript.fromSavedOrBank(prefs);
        probeCoreHealthAsyncIfStale(true);
    }

    public static void notifyCompanionMcpChanged() {
        try {
            MainActivity a = activeUiRef.get();
            if (a != null) {
                a.emitJs("window.Auto2D && window.Auto2D.loadMcpConnectors();window.refreshState && window.refreshState();");
            }
        } catch (Exception ignored) {}
    }

    private void probeCoreHealthAsyncIfStale(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && (now - lastCoreProbeAtMs) < 3500L) return;
        lastCoreProbeAtMs = now;
        new Thread(() -> {
            String liveBase = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
            coreHttpOnlineCached = !liveBase.isEmpty();
        }, "JarvisCoreHealthProbe").start();
    }

    public StoryScript getCurrentScript() {
        return currentScript;
    }

    public void setCurrentScript(StoryScript s) {
        if (s != null) this.currentScript = s;
    }

    @JavascriptInterface
    public String getStateJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("packageName", act.getPackageName());
            root.put("sha1", SHA1_FINGERPRINT);
            root.put("ytRedirect", OAuthManager.YT_REDIRECT_URI);
            root.put("igRedirect", OAuthManager.IG_REDIRECT_URI);
            root.put("bundleVersion", prefs.getBundleUpdatedAt());
            root.put("liveBundleUrl", prefs.getLiveBundleUrl());
            root.put("safFolderSet", !prefs.getSafTreeUri().isEmpty());

            // Video config
            root.put("theme", prefs.getTheme());
            root.put("contentFormat", prefs.getContentFormat());
            root.put("aspect", prefs.getAspect());
            root.put("durationSec", prefs.getDurationSec());
            root.put("lang", prefs.getLang());
            root.put("bgm", prefs.getBgm());
            root.put("ttsSpeedPct", prefs.getTtsSpeedPct());
            root.put("ttsPitchPct", prefs.getTtsPitchPct());
            root.put("selectedSongName", prefs.getSelectedSongName());
            root.put("selectedSongSource", prefs.getSelectedSongSource());

            // Script
            currentScript = StoryScript.fromSavedOrBank(prefs);
            JSONObject scObj = new JSONObject();
            scObj.put("title", currentScript.title);
            JSONArray scArr = new JSONArray();
            for (StoryScript.Scene sc : currentScript.scenes) {
                scArr.put(new JSONObject()
                    .put("badge", sc.badge)
                    .put("narration", sc.narration)
                    .put("subtitle", sc.subtitle)
                    .put("mood", sc.mood));
            }
            scObj.put("scenes", scArr);
            root.put("script", scObj);

            // Accounts & OAuth status
            root.put("googleConnected", prefs.isGoogleWorkspaceConnected());
            root.put("googleBasicConnected", prefs.isGoogleBasicConnected());
            root.put("googleScopes", prefs.getGoogleScopes());
            root.put("googleEmail", prefs.getGoogleEmail());
            root.put("googleName", prefs.getGoogleName());
            root.put("ytConnected", prefs.isYtConnected());
            root.put("ytChannelName", prefs.getYtChannelName());
            root.put("ytClientId", prefs.getYtClientId());
            root.put("ytPrivacy", prefs.getYtPrivacy());
            root.put("ytAuto", prefs.isYtAutoUpload());

            root.put("igConnected", prefs.isIgConnected());
            root.put("igUsername", prefs.getIgUsername());
            root.put("igAppId", prefs.getIgAppId());
            root.put("igAppSecret", prefs.getIgAppSecret());
            root.put("igBridgeUrl", prefs.getIgBridgeUrl());
            root.put("igAuto", prefs.isIgAutoUpload());

            root.put("fbConnected", prefs.isFbConnected());
            root.put("fbPageName", prefs.getFbPageName());
            root.put("fbAuto", prefs.isFbAutoUpload());

            root.put("webhookUrl", prefs.getWebhookUrl());
            root.put("webhookToken", prefs.getWebhookToken());
            root.put("webhookAuto", prefs.isWebhookAuto());

            // Schedule & Multi-Day Campaign / Queue
            root.put("schedEnabled", prefs.isScheduleEnabled());
            root.put("schedHour", prefs.getScheduleHour());
            root.put("schedMinute", prefs.getScheduleMinute());
            root.put("lastRun", prefs.getLastRunSummary());
            root.put("campaignDaysTotal", prefs.getCampaignDaysTotal());
            root.put("campaignDaysLeft", prefs.getCampaignDaysLeft());
            root.put("campaignTopic", prefs.getCampaignTopic());
            root.put("campaignSongName", prefs.getCampaignSongName());
            root.put("plannedQueue", new JSONArray(prefs.getPlannedQueueJson()));

            // Optional APIs, Multi-Provider AI Engine & Trends
            root.put("useGemini", prefs.isUseGemini());
            root.put("geminiKey", prefs.getGeminiKey());
            root.put("geminiBackupKeys", prefs.getGeminiBackupKeys());
            root.put("jarvisAccounts", prefs.getJarvisAccounts());
            root.put("geminiModel", prefs.getGeminiModel());
            root.put("activeAiProvider", prefs.getActiveAiProvider());
            root.put("aiFallbackEnabled", prefs.isAiFallbackEnabled());
            try { root.put("aiProviders", new JSONObject(prefs.getAiProvidersJson())); } catch (Exception ignored) {}
            root.put("aiProviderPresets", AiProviderClient.buildPresetsJson().optJSONArray("presets"));
            root.put("fetchedModels", new JSONArray(prefs.getFetchedModelsJson()));
            root.put("autoTrendMode", prefs.isAutoTrendMode());
            root.put("trendGeo", prefs.getTrendGeo());

            // Multi-Provider Video Studio & All Plugin Settings
            root.put("videoProvider", prefs.getVideoProvider());
            root.put("pexelsKey", prefs.getPexelsKey());
            root.put("pixabayKey", prefs.getPixabayKey());
            root.put("klipyKey", prefs.getKlipyKey());
            root.put("giphyKey", prefs.getGiphyKey());
            root.put("hfVideoToken", prefs.getHfVideoToken());
            root.put("hfVideoModel", prefs.getHfVideoModel());
            root.put("veoModel", prefs.getVeoModel());
            root.put("falKey", prefs.getFalKey());
            root.put("falVideoModel", prefs.getFalVideoModel());
            root.put("replicateKey", prefs.getReplicateKey());
            root.put("replicateVideoModel", prefs.getReplicateVideoModel());
            root.put("pollinationsKey", prefs.getPollinationsKey());
            root.put("pollinationsVideoModel", prefs.getPollinationsVideoModel());
            root.put("customVideoUrl", prefs.getCustomVideoUrl());
            root.put("customVideoKey", prefs.getCustomVideoKey());
            root.put("customVideoModel", prefs.getCustomVideoModel());
            root.put("wireflowWorkflowId", prefs.getWireflowWorkflowId());
            for (String[] vp : new String[][]{
                {"wireflowKey", "wireflow"}, {"kieKey", "kie"}, {"wavespeedKey", "wavespeed"},
                {"piapiKey", "piapi"}, {"eachlabsKey", "eachlabs"}, {"minimaxKey", "minimax"},
                {"ai302Key", "302ai"}, {"lumaKey", "luma"}
            }) {
                root.put(vp[0], prefs.getNamedVideoKey(vp[1]));
            }

            root.put("narrateSteps", prefs.isNarrateSteps());
            root.put("continuousFollowUp", prefs.isContinuousFollowUp());
            root.put("orbAlwaysListening", prefs.isOrbAlwaysListening());
            root.put("autoMinimizeSec", prefs.getAutoMinimizeSec());
            root.put("smartRouterEnabled", prefs.isSmartRouterEnabled());
            root.put("bootAutoStart", prefs.isBootAutoStart());
            root.put("autoTalkOnCall", prefs.isAutoTalkOnCall());
            root.put("autoAnswerCalls", prefs.isAutoAnswerCalls());
            root.put("ttsProvider", prefs.getTtsProvider());
            root.put("elevenLabsKey", prefs.getElevenLabsKey());
            root.put("elevenLabsVoiceId", prefs.getElevenLabsVoiceId());
            root.put("openAiTtsKey", prefs.getOpenAiTtsKey());
            root.put("openAiTtsVoice", prefs.getOpenAiTtsVoice());
            root.put("voipWebhookUrl", prefs.getVoipWebhookUrl());
            root.put("githubToken", prefs.getGithubToken());
            root.put("vercelToken", prefs.getVercelToken());
            root.put("googleCloudApiKey", prefs.getGoogleCloudApiKey());
            root.put("hasGithubToken", !prefs.getGithubToken().isEmpty());
            root.put("hasVercelToken", !prefs.getVercelToken().isEmpty());
            root.put("hasGoogleCloudKey", !prefs.getGoogleCloudApiKey().isEmpty());
            root.put("lastAutoUploadDate", prefs.getLastAutoUploadDate());

            // Jarvis God-Mode, Permissions, Termux & AntiGravity Telemetry
            boolean permMic = act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permNotif = Build.VERSION.SDK_INT < 33 || act.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permPhone = act.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == android.content.pm.PackageManager.PERMISSION_GRANTED
                && act.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED
                && act.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permContacts = act.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permOverlay = android.provider.Settings.canDrawOverlays(act);
            boolean permAcc = JarvisAccessibilityService.isSystemAccessibilityActive(act);
            boolean permAssist = act.isDefaultAssistantHeld();
            boolean permNotifListener = JarvisNotificationService.isServiceEnabled();
            boolean permInstallApk = Build.VERSION.SDK_INT < 26 || act.getPackageManager().canRequestPackageInstalls();
            boolean permCamera = act.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permLocation = act.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                || act.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permBluetooth = Build.VERSION.SDK_INT < 31 || act.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permMedia = Build.VERSION.SDK_INT >= 33
                ? (act.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    && act.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                : act.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean permAllFiles = act.isAllFilesAccessGranted();
            boolean permWrite = JarvisSystemController.canWriteSettings(act);
            boolean permDnd = JarvisSystemController.hasDndAccess(act);
            boolean permBattery = false;
            try {
                android.os.PowerManager pm = (android.os.PowerManager) act.getSystemService(Context.POWER_SERVICE);
                permBattery = pm != null && pm.isIgnoringBatteryOptimizations(act.getPackageName());
            } catch (Exception ignored) {}

            JSONObject perms = new JSONObject();
            perms.put("mic", permMic);
            perms.put("notif", permNotif);
            perms.put("phone", permPhone);
            perms.put("contacts", permContacts);
            perms.put("camera", permCamera);
            perms.put("location", permLocation);
            perms.put("bluetooth", permBluetooth);
            perms.put("media", permMedia);
            perms.put("allFiles", permAllFiles);
            perms.put("overlay", permOverlay);
            perms.put("accessibility", permAcc);
            perms.put("assistant", permAssist);
            perms.put("notifListener", permNotifListener);
            perms.put("installApk", permInstallApk);
            perms.put("battery", permBattery);
            perms.put("writeSettings", permWrite);
            perms.put("dnd", permDnd);
            perms.put("usageAccess", JarvisForegroundService.hasUsageStatsPermission(act));
            perms.put("writeSecureSettings", JarvisForegroundService.hasWriteSecureSettingsPermission(act));
            // Essential core permissions so user is never trapped when optional OEM toggles fail
            boolean allCore = permMic && permNotif && permOverlay;
            boolean allPower = allCore && permPhone && permContacts && permAcc;
            perms.put("allGranted", allCore);
            perms.put("allPowerGranted", allPower);
            root.put("perms", perms);
            root.put("directAgyVoiceMode", prefs.isDirectAgyVoiceMode());
            root.put("dynamicSkills", JarvisDynamicSkillEngine.loadAll(act));

            root.put("termuxHttpUrl", prefs.getTermuxHttpUrl());
            root.put("jarvisEnabled", prefs.isJarvisEnabled());
            root.put("jarvisRunning", JarvisForegroundService.isServiceRunning());
            boolean josInst = false;
            try {
                act.getPackageManager().getPackageInfo("com.israil.jarvisos", 0);
                josInst = true;
            } catch (Exception ignored) {}
            boolean josConn = false;
            int josToolsCnt = 0;
            JSONObject josSpec = findStandaloneMcpSpec("jarvis_os", null);
            if (josSpec != null && josSpec.optBoolean("connected", false)) {
                josConn = true;
                JSONArray jt = josSpec.optJSONArray("tools");
                josToolsCnt = jt != null ? jt.length() : 0;
            }
            root.put("jarvisOsInstalled", josInst);
            root.put("jarvisOsMcpConnected", josConn && josInst);
            root.put("jarvisOsMcpToolCount", josToolsCnt);
            boolean wsConn = JarvisForegroundService.isBridgeConnected();
            probeCoreHealthAsyncIfStale(false);
            root.put("bridgeConnected", wsConn);
            root.put("coreHttpOnline", coreHttpOnlineCached || wsConn);
            JSONObject mStats = prefs.getMemoryDb().getStatsJson();
            root.put("memoryFactsCount", mStats.optLong("totalFacts", 0));
            root.put("memoryTurnsCount", mStats.optLong("totalTurns", 0));
            root.put("memoryDaysCount", mStats.optLong("totalDays", 0));
            root.put("chatHistoryCount", prefs.getPersistentChatArray().length());
            root.put("overlayShowing", JarvisForegroundService.isOverlayShowing());
            root.put("wakeEnabled", prefs.isWakeWordEnabled());
            root.put("liveCallActive", JarvisForegroundService.isLiveCallActive());
            root.put("cameraVideoActive", JarvisForegroundService.isCameraVideoActive());
            root.put("cameraFront", JarvisForegroundService.isFrontCameraActive());
            root.put("speakerOn", JarvisForegroundService.isSpeakerOn());
            root.put("gamePlaying", JarvisForegroundService.isGamePlaying());
            root.put("gameStatus", JarvisForegroundService.getGameStatusText());
            root.put("speechRatePct", prefs.getSpeechRatePct());
            root.put("jarvisVoiceName", prefs.getJarvisVoiceName());
            root.put("liveModel", prefs.getGeminiLiveModel());
            root.put("agyConnected", prefs.isAntiGravityConnected());
            root.put("agyModel", prefs.getAgyModel());
            root.put("agyEffort", prefs.getAgyEffort());
            root.put("autoBankShield", prefs.isAutoBankShieldEnabled());
            root.put("autoRestoreAccOnBankExit", prefs.isAutoRestoreAccOnBankExit());
            root.put("backToOrbEnabled", prefs.isBackToOrbEnabled());
            root.put("adBonusCredits", prefs.getAdBonusCredits());
            root.put("developerName", "Israil");
            root.put("studioName", "CineForge 3D");
            if (act.getAdsManager() != null) {
                root.put("adsStatus", act.getAdsManager().getStatusJson());
            }
            root.put("bankShieldDisableAcc", prefs.isBankShieldDisableAccessibility());
            root.put("bankSafePaused", prefs.isBankSafePaused());
            root.put("wakePhraseMode", prefs.getWakePhraseMode());
            root.put("screenStreamActive", JarvisForegroundService.isScreenStreamActive());
            root.put("alwaysWatchScreen", prefs.isAlwaysWatchScreen());
            root.put("autoSpeakAlerts", prefs.isAutoSpeakAlerts());
            root.put("keepAccessibilityAutoOn", prefs.isKeepAccessibilityAutoOn());
            root.put("sponsorAdUrl", prefs.getSponsorAdUrl());
            root.put("otherAccessibilityServices", JarvisAccessibilityService.getOtherEnabledAccessibilityServices(act));

            // Installed Creator & Social Apps
            JSONArray socArr = new JSONArray();
            for (SocialUploader.CreatorApp ca : SocialUploader.SOCIAL_APPS) {
                socArr.put(new JSONObject()
                    .put("icon", ca.icon)
                    .put("name", ca.name)
                    .put("pkg", ca.pkg)
                    .put("role", ca.role)
                    .put("installed", SocialUploader.isAppInstalled(act, ca.pkg)));
            }
            root.put("socialApps", socArr);

            JSONArray edArr = new JSONArray();
            for (SocialUploader.CreatorApp ca : SocialUploader.EDITOR_APPS) {
                edArr.put(new JSONObject()
                    .put("icon", ca.icon)
                    .put("name", ca.name)
                    .put("pkg", ca.pkg)
                    .put("role", ca.role)
                    .put("installed", SocialUploader.isAppInstalled(act, ca.pkg)));
            }
            root.put("editorApps", edArr);

            // Vault files
            JSONArray vaultArr = new JSONArray();
            File vDir = VideoRenderer2D.getVaultDir(act);
            File[] mp4s = vDir.listFiles((d, name) -> name.endsWith(".mp4"));
            if (mp4s != null) {
                Arrays.sort(mp4s, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (File f : mp4s) {
                    String thumbName = f.getName().replace(".mp4", ".png");
                    File tf = new File(vDir, thumbName);
                    vaultArr.put(new JSONObject()
                        .put("name", f.getName())
                        .put("sizeKb", f.length() / 1024L)
                        .put("thumbUri", encodeTinyThumbDataUri(tf)));
                }
            }
            root.put("vault", vaultArr);
            root.put("logs", prefs.getLogs());
            return root.toString();
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    @JavascriptInterface
    public void saveSettings(String json) {
        try {
            JSONObject j = new JSONObject(json);
            if (j.has("theme")) prefs.setTheme(j.getInt("theme"));
            if (j.has("contentFormat")) prefs.setContentFormat(j.getInt("contentFormat"));
            if (j.has("aspect")) prefs.setAspect(j.getInt("aspect"));
            if (j.has("durationSec")) prefs.setDurationSec(j.getInt("durationSec"));
            if (j.has("lang")) prefs.setLang(j.getString("lang"));
            if (j.has("bgm")) prefs.setBgm(j.getInt("bgm"));
            if (j.has("ttsSpeedPct")) prefs.setTtsSpeedPct(j.getInt("ttsSpeedPct"));
            if (j.has("ttsPitchPct")) prefs.setTtsPitchPct(j.getInt("ttsPitchPct"));

            if (j.has("ytClientId")) prefs.setYtClientId(j.getString("ytClientId"));
            if (j.has("ytPrivacy")) prefs.setYtPrivacy(j.getString("ytPrivacy"));
            if (j.has("ytAuto")) prefs.setYtAutoUpload(j.getBoolean("ytAuto"));

            if (j.has("igAppId")) prefs.setIgAppId(j.getString("igAppId"));
            if (j.has("igAppSecret")) prefs.setIgAppSecret(j.getString("igAppSecret"));
            if (j.has("igBridgeUrl")) prefs.setIgBridgeUrl(j.getString("igBridgeUrl"));
            if (j.has("igAuto")) prefs.setIgAutoUpload(j.getBoolean("igAuto"));
            if (j.has("fbAuto")) prefs.setFbAutoUpload(j.getBoolean("fbAuto"));

            if (j.has("webhookUrl")) prefs.setWebhookUrl(j.getString("webhookUrl"));
            if (j.has("webhookToken")) prefs.setWebhookToken(j.getString("webhookToken"));
            if (j.has("webhookAuto")) prefs.setWebhookAuto(j.getBoolean("webhookAuto"));

            if (j.has("useGemini")) prefs.setUseGemini(j.getBoolean("useGemini"));
            if (j.has("geminiKey")) prefs.setGeminiKey(j.getString("geminiKey"));
            if (j.has("geminiBackupKeys")) prefs.setGeminiBackupKeys(j.getString("geminiBackupKeys"));
            if (j.has("geminiKey") || j.has("geminiBackupKeys")) prefs.reconcileJarvisAccountsFromLegacyFields();
            if (j.has("geminiModel")) prefs.setGeminiModel(j.getString("geminiModel"));
            if (j.has("activeAiProvider")) prefs.setActiveAiProvider(j.getString("activeAiProvider"));
            if (j.has("aiFallbackEnabled")) prefs.setAiFallbackEnabled(j.getBoolean("aiFallbackEnabled"));
            if (j.has("aiProviders") && j.optJSONObject("aiProviders") != null) {
                prefs.setAiProvidersJson(j.getJSONObject("aiProviders").toString());
            }

            if (j.has("videoProvider")) prefs.setVideoProvider(j.getString("videoProvider"));
            if (j.has("pexelsKey")) prefs.setPexelsKey(j.getString("pexelsKey"));
            if (j.has("pixabayKey")) prefs.setPixabayKey(j.getString("pixabayKey"));
            if (j.has("klipyKey")) prefs.setKlipyKey(j.getString("klipyKey"));
            if (j.has("giphyKey")) prefs.setGiphyKey(j.getString("giphyKey"));
            if (j.has("hfVideoToken")) prefs.setHfVideoToken(j.getString("hfVideoToken"));
            if (j.has("hfVideoModel")) prefs.setHfVideoModel(j.getString("hfVideoModel"));
            if (j.has("veoModel")) prefs.setVeoModel(j.getString("veoModel"));
            if (j.has("falKey")) prefs.setFalKey(j.getString("falKey"));
            if (j.has("falVideoModel")) prefs.setFalVideoModel(j.getString("falVideoModel"));
            if (j.has("replicateKey")) prefs.setReplicateKey(j.getString("replicateKey"));
            if (j.has("replicateVideoModel")) prefs.setReplicateVideoModel(j.getString("replicateVideoModel"));
            if (j.has("pollinationsKey")) prefs.setPollinationsKey(j.getString("pollinationsKey"));
            if (j.has("pollinationsVideoModel")) prefs.setPollinationsVideoModel(j.getString("pollinationsVideoModel"));
            if (j.has("customVideoUrl")) prefs.setCustomVideoUrl(j.getString("customVideoUrl"));
            if (j.has("customVideoKey")) prefs.setCustomVideoKey(j.getString("customVideoKey"));
            if (j.has("customVideoModel")) prefs.setCustomVideoModel(j.getString("customVideoModel"));
            if (j.has("wireflowWorkflowId")) prefs.setWireflowWorkflowId(j.getString("wireflowWorkflowId"));
            for (String[] vp : new String[][]{
                {"wireflowKey", "wireflow"}, {"kieKey", "kie"}, {"wavespeedKey", "wavespeed"},
                {"piapiKey", "piapi"}, {"eachlabsKey", "eachlabs"}, {"minimaxKey", "minimax"},
                {"ai302Key", "302ai"}, {"lumaKey", "luma"}
            }) {
                if (j.has(vp[0])) prefs.setNamedVideoKey(vp[1], j.getString(vp[0]));
            }

            if (j.has("narrateSteps")) prefs.setNarrateSteps(j.getBoolean("narrateSteps"));
            if (j.has("continuousFollowUp")) prefs.setContinuousFollowUp(j.getBoolean("continuousFollowUp"));
            if (j.has("orbAlwaysListening")) prefs.setOrbAlwaysListening(j.getBoolean("orbAlwaysListening"));
            if (j.has("autoMinimizeSec")) prefs.setAutoMinimizeSec(j.getInt("autoMinimizeSec"));
            if (j.has("smartRouterEnabled")) prefs.setSmartRouterEnabled(j.getBoolean("smartRouterEnabled"));
            if (j.has("bootAutoStart")) prefs.setBootAutoStart(j.getBoolean("bootAutoStart"));
            if (j.has("autoTalkOnCall")) prefs.setAutoTalkOnCall(j.getBoolean("autoTalkOnCall"));
            if (j.has("alwaysWatchScreen")) prefs.setAlwaysWatchScreen(j.getBoolean("alwaysWatchScreen"));
            if (j.has("autoSpeakAlerts")) prefs.setAutoSpeakAlerts(j.getBoolean("autoSpeakAlerts"));
            if (j.has("keepAccessibilityAutoOn")) prefs.setKeepAccessibilityAutoOn(j.getBoolean("keepAccessibilityAutoOn"));
            if (j.has("sponsorAdUrl")) prefs.setSponsorAdUrl(j.getString("sponsorAdUrl"));
            if (j.has("autoAnswerCalls")) prefs.setAutoAnswerCalls(j.getBoolean("autoAnswerCalls"));
            if (j.has("backToOrbEnabled")) prefs.setBackToOrbEnabled(j.getBoolean("backToOrbEnabled"));

            if (j.has("autoTrendMode")) prefs.setAutoTrendMode(j.getBoolean("autoTrendMode"));
            if (j.has("trendGeo")) prefs.setTrendGeo(j.getString("trendGeo"));
            if (j.has("liveBundleUrl")) prefs.setLiveBundleUrl(j.getString("liveBundleUrl"));
            if (j.has("termuxHttpUrl")) {
                prefs.setTermuxHttpUrl(j.getString("termuxHttpUrl"));
                if (prefs.isJarvisEnabled() && JarvisForegroundService.isServiceRunning()) {
                    Intent u = new Intent(act, JarvisForegroundService.class);
                    u.setAction(JarvisForegroundService.ACTION_UPDATE_URL);
                    if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(u); else act.startService(u);
                }
            }
            if (j.has("geminiKey") || j.has("geminiModel") || j.has("lang") || j.has("activeAiProvider") || j.has("aiProviders")) {
                if (prefs.isJarvisEnabled() && JarvisForegroundService.isServiceRunning()) {
                    Intent sp = new Intent(act, JarvisForegroundService.class);
                    sp.setAction(JarvisForegroundService.ACTION_SYNC_PREFS);
                    if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(sp); else act.startService(sp);
                }
                syncSettingsToJarvisCoreAsync();
            }
            if (j.has("speechRatePct")) prefs.setSpeechRatePct(j.getInt("speechRatePct"));
            if (j.has("jarvisVoiceName")) prefs.setJarvisVoiceName(j.getString("jarvisVoiceName"));
            if (j.has("liveModel")) prefs.setGeminiLiveModel(j.getString("liveModel"));
            if (j.has("ttsProvider")) prefs.setTtsProvider(j.getString("ttsProvider"));
            if (j.has("elevenLabsKey")) prefs.setElevenLabsKey(j.getString("elevenLabsKey"));
            if (j.has("elevenLabsVoiceId")) prefs.setElevenLabsVoiceId(j.getString("elevenLabsVoiceId"));
            if (j.has("openAiTtsKey")) prefs.setOpenAiTtsKey(j.getString("openAiTtsKey"));
            if (j.has("openAiTtsVoice")) prefs.setOpenAiTtsVoice(j.getString("openAiTtsVoice"));
            if (j.has("voipWebhookUrl")) prefs.setVoipWebhookUrl(j.getString("voipWebhookUrl"));
            boolean deployChanged = false;
            if (j.has("githubToken")) { prefs.setGithubToken(j.getString("githubToken")); deployChanged = true; }
            if (j.has("vercelToken")) { prefs.setVercelToken(j.getString("vercelToken")); deployChanged = true; }
            if (j.has("googleCloudApiKey")) { prefs.setGoogleCloudApiKey(j.getString("googleCloudApiKey")); deployChanged = true; }
            if (deployChanged) syncSettingsToJarvisCoreAsync();

            if (j.has("script")) {
                prefs.setCustomScriptJson(j.getJSONObject("script").toString());
            }
            currentScript = StoryScript.fromSavedOrBank(prefs);
        } catch (Exception e) {
            toast("Save error: " + e.getMessage());
        }
    }

    @JavascriptInterface
    public String nextRandomStory() {
        int idx = prefs.nextEpisodeIndex(StoryScript.bankCount());
        currentScript = StoryScript.fromBank(idx, prefs.getLang(), prefs.getTheme(),
            prefs.getAspect(), prefs.getBgm(), prefs.getDurationSec());
        prefs.setCustomScriptJson(currentScript.toJson());
        return getStateJson();
    }

    @JavascriptInterface
    public void renderNow(String scriptJson) {
        renderInternal(scriptJson, false);
    }

    @JavascriptInterface
    public boolean toggleOrbAlwaysListening() {
        boolean next = !prefs.isOrbAlwaysListening();
        prefs.setOrbAlwaysListening(next);
        if (prefs.isJarvisEnabled() && JarvisForegroundService.isServiceRunning()) {
            Intent sp = new Intent(act, JarvisForegroundService.class);
            sp.setAction(JarvisForegroundService.ACTION_SYNC_PREFS);
            if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(sp); else act.startService(sp);
        }
        toast(next ? "🎙️ Orb Always Listening ON" : "🎙️ Orb Push-to-Talk Mode");
        return next;
    }

    @JavascriptInterface
    public void renderForChat(String scriptJson) {
        renderInternal(scriptJson, true);
    }

    private void renderInternal(String scriptJson, boolean fromChat) {
        String topicHintFromStub = "";
        int sceneCountHint = 0;
        if (scriptJson != null && !scriptJson.trim().isEmpty()) {
            try {
                JSONObject stub = new JSONObject(scriptJson);
                JSONArray arr = stub.optJSONArray("scenes");
                sceneCountHint = arr != null ? arr.length() : 0;
                topicHintFromStub = stub.optString("title", "").trim();
                if (sceneCountHint >= 2) {
                    prefs.setCustomScriptJson(scriptJson);
                    currentScript = StoryScript.fromSavedOrBank(prefs);
                }
            } catch (Exception ignored) {}
        } else {
            currentScript = StoryScript.fromSavedOrBank(prefs);
        }
        final String expandTopic = topicHintFromStub;
        final int expandCount = sceneCountHint;
        new Thread(() -> {
            try {
                if (fromChat && expandCount == 1 && !expandTopic.isEmpty()) {
                    act.emitJs("window.onChatRenderProgress && window.onChatRenderProgress(8, 'AI 4-सीन स्क्रिप्ट लिख रहा है...');");
                    currentScript = StoryScript.generateForContentFormat(prefs, prefs.getContentFormat(), expandTopic);
                }
                VideoRenderer2D.RenderResult rr = VideoRenderer2D.render(act, prefs, currentScript, (pct, st) -> {
                    String fn = fromChat ? "window.onChatRenderProgress" : "window.onRenderProgress";
                    act.emitJs(fn + " && " + fn + "(" + pct + "," + JSONObject.quote(st) + ");");
                });
                prefs.addLog("Rendered CineForge 3D film: " + rr.mp4File.getName() + " (" + Math.round(rr.durationSec) + "s)");
                if (fromChat) {
                    JSONObject res = new JSONObject()
                        .put("ok", true)
                        .put("name", rr.mp4File.getName())
                        .put("videoUri", MediaContentProvider.uriForVaultFile(rr.mp4File.getName()).toString())
                        .put("sizeKb", rr.mp4File.length() / 1024L)
                        .put("durationSec", Math.round(rr.durationSec))
                        .put("title", rr.script.title)
                        .put("thumbUri", encodeTinyThumbDataUri(rr.thumbFile));
                    act.emitJs("window.onChatVideoReady && window.onChatVideoReady(" + res.toString() + ");");
                } else {
                    act.emitJs("window.onRenderComplete && window.onRenderComplete(true," + JSONObject.quote(rr.mp4File.getName()) + ");");
                    act.triggerInterstitialAfterRender();
                }
            } catch (Exception e) {
                prefs.addLog("Render error: " + e.getMessage());
                if (fromChat) {
                    act.emitJs("window.onChatVideoReady && window.onChatVideoReady({ok:false,error:" + JSONObject.quote(String.valueOf(e.getMessage())) + "});");
                } else {
                    act.emitJs("window.onRenderComplete && window.onRenderComplete(false," + JSONObject.quote(String.valueOf(e.getMessage())) + ");");
                }
            }
        }).start();
    }

    @JavascriptInterface
    public String connectYouTube(String clientId) {
        if (clientId != null && !clientId.trim().isEmpty()) {
            prefs.setYtClientId(clientId.trim());
        }
        if (prefs.getYtClientId().isEmpty()) {
            copyText(SHA1_FINGERPRINT);
            return "NEED_CLIENT_ID";
        }
        return OAuthManager.launchYouTubeOAuth(act, prefs) ? "OPENED" : "ERROR";
    }

    @JavascriptInterface
    public String connectMeta(String appId) {
        if (appId != null && !appId.trim().isEmpty()) {
            prefs.setIgAppId(appId.trim());
        }
        if (prefs.getIgAppId().isEmpty()) {
            copyText(OAuthManager.IG_REDIRECT_URI);
            return "NEED_APP_ID";
        }
        return OAuthManager.launchMetaOAuth(act, prefs) ? "OPENED" : "ERROR";
    }

    @JavascriptInterface
    public void verifyMetaToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            toast("पहले Meta Graph Token डालें");
            return;
        }
        new Thread(() -> {
            String res = OAuthManager.verifyAndSaveMetaToken(act, prefs, token.trim());
            act.emitJs("window.onAuthVerifyResult && window.onAuthVerifyResult(" + JSONObject.quote(res) + ");");
        }).start();
    }

    @JavascriptInterface
    public void disconnectPlatform(String which) {
        if ("youtube".equals(which)) prefs.clearYtAuth();
        else if ("instagram".equals(which)) prefs.clearIgAuth();
        else if ("facebook".equals(which)) prefs.clearFbAuth();
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void setSchedule(boolean enabled, int hour, int min, boolean yt, boolean ig, boolean fb, boolean hook) {
        prefs.setScheduleEnabled(enabled);
        prefs.setScheduleTime(hour, min);
        prefs.setYtAutoUpload(yt);
        prefs.setIgAutoUpload(ig);
        prefs.setFbAutoUpload(fb);
        prefs.setWebhookAuto(hook);
        DailyScheduler.applySchedule(act, prefs);
        toast(enabled ? String.format(Locale.US, "शेड्यूल सेट: %02d:%02d", hour, min) : "शेड्यूल बंद किया गया");
    }

    @JavascriptInterface
    public void runAutoPilotNow() {
        Intent svc = new Intent(act, AutoPilotService.class);
        svc.putExtra("auto_upload", true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) act.startForegroundService(svc);
        else act.startService(svc);
        toast("Auto-Pilot बैकग्राउंड में शुरू हो गया!");
    }

    @JavascriptInterface
    public void uploadVaultFile(String filename, String platform) {
        File mp4 = new File(VideoRenderer2D.getVaultDir(act), filename);
        if (!mp4.exists()) {
            toast("फ़ाइल नहीं मिली");
            return;
        }
        new Thread(() -> {
            SocialUploader.UploadOutcome out;
            if ("youtube".equals(platform)) out = SocialUploader.uploadToYouTube(prefs, mp4, currentScript);
            else if ("instagram".equals(platform)) out = SocialUploader.uploadToInstagramReels(prefs, mp4, currentScript);
            else if ("facebook".equals(platform)) out = SocialUploader.uploadToFacebookReels(prefs, mp4, currentScript);
            else out = SocialUploader.triggerCreatorWebhook(prefs, mp4, currentScript);

            act.emitJs("window.onUploadResult && window.onUploadResult(" + out.ok + "," + JSONObject.quote(out.message) + ");");
        }).start();
    }

    @JavascriptInterface
    public void shareToCreatorApp(String filename, String pkg) {
        File f = new File(VideoRenderer2D.getVaultDir(act), filename);
        if (f.exists()) {
            SocialUploader.shareToApp(act, f, pkg, currentScript.fullCaption());
        }
    }

    @JavascriptInterface
    public void playVaultVideo(String filename) {
        File mp4 = new File(VideoRenderer2D.getVaultDir(act), filename);
        if (mp4.exists()) {
            act.runOnUiThread(() -> act.showVideoPlayerDialog(mp4));
        }
    }

    @JavascriptInterface
    public void deleteVaultFile(String filename) {
        File dir = VideoRenderer2D.getVaultDir(act);
        new File(dir, filename).delete();
        new File(dir, filename.replace(".mp4", ".png")).delete();
    }

    @JavascriptInterface
    public void askAssistant(String msg) {
        new Thread(() -> {
            try {
                StudioAssistant.ChatOutcome out = StudioAssistant.ask(act, prefs, currentScript, msg);
                if (out != null && out.editedApp && out.updatedScript != null) {
                    currentScript = out.updatedScript;
                }
                String replyStr = (out != null && out.replyText != null && !out.replyText.trim().isEmpty())
                        ? out.replyText
                        : "Done.";
                JSONObject j = new JSONObject()
                    .put("reply", replyStr)
                    .put("executedCmds", out != null ? out.executedCmds : "")
                    .put("edited", out != null && out.editedApp)
                    .put("renderNow", out != null && out.triggerRender)
                    .put("runAutoPilotNow", out != null && out.triggerAutoPilotNow);
                act.emitJs("window.onAssistantReply && window.onAssistantReply(" + j.toString() + ");");
            } catch (Throwable t) {
                try {
                    JSONObject err = new JSONObject().put("reply", "Error: " + String.valueOf(t.getMessage()));
                    act.emitJs("window.onAssistantReply && window.onAssistantReply(" + err.toString() + ");");
                } catch (Exception ignored) {}
            }
        }).start();
    }

    @JavascriptInterface
    public void startCampaign(int days, int hour, int min, String topic) {
        prefs.setScheduleTime(hour, min);
        prefs.startCampaign(days, topic, prefs.getTheme(), prefs.getSelectedSongName(), prefs.getSelectedSongSource());
        DailyScheduler.applySchedule(act, prefs);
        toast(days + "-दिन का कैंपेन शुरू!");
    }

    @JavascriptInterface
    public void stopCampaign() {
        prefs.clearCampaign();
        DailyScheduler.applySchedule(act, prefs);
        toast("कैंपेन बंद किया गया");
    }

    @JavascriptInterface
    public void planVaultForDate(String filename, String dateStr, int hour, int min) {
        CampaignQueue.PlannedPost p = new CampaignQueue.PlannedPost();
        p.date = CampaignQueue.resolveDate(dateStr, 1);
        p.hour = hour;
        p.minute = min;
        p.vaultFile = filename;
        CampaignQueue.enqueue(prefs, p);
        DailyScheduler.applySchedule(act, prefs);
        toast(p.date + " को वीडियो शेड्यूल हो गया!");
    }

    @JavascriptInterface
    public void removePlannedPost(String id) {
        CampaignQueue.removeByIdOrDate(prefs, id);
        DailyScheduler.applySchedule(act, prefs);
    }

    @JavascriptInterface
    public void clearPlannedQueue() {
        CampaignQueue.clearAll(prefs);
        DailyScheduler.applySchedule(act, prefs);
        toast("पूरी तारीख़-वार क्यू साफ़ हो गई");
    }

    @JavascriptInterface
    public void searchSongs(String query) {
        new Thread(() -> {
            java.util.List<MusicCatalog.SongTrack> tracks = MusicCatalog.searchSongs(query);
            JSONArray arr = new JSONArray();
            for (MusicCatalog.SongTrack t : tracks) {
                try {
                    arr.put(new JSONObject()
                        .put("title", t.title)
                        .put("artist", t.artist)
                        .put("source", t.source)
                        .put("streamUrl", t.streamUrl)
                        .put("artworkUrl", t.artworkUrl));
                } catch (Exception ignored) {}
            }
            act.emitJs("window.onSongsLoaded && window.onSongsLoaded(" + arr.toString() + ");");
        }).start();
    }

    @JavascriptInterface
    public void selectSong(String name, String source) {
        prefs.setSelectedSong(name, source);
        toast("गाना सेट: " + prefs.getSelectedSongName());
    }

    @JavascriptInterface
    public void clearSong() {
        prefs.clearSelectedSong();
        toast("कस्टम गाना हटा दिया (डिफ़ॉल्ट म्यूज़िक)");
    }

    @JavascriptInterface
    public void pickPhoneAudio() {
        act.runOnUiThread(act::launchAudioPicker);
    }

    @JavascriptInterface
    public void pickChatMedia() {
        act.runOnUiThread(act::launchChatMediaPicker);
    }

    @JavascriptInterface
    public void clearChatMedia() {
        MediaLinkAnalyzer.consumePendingAttachment();
    }

    @JavascriptInterface
    public String getPendingChatMedia() {
        return MediaLinkAnalyzer.getPendingAttachmentSummary().toString();
    }

    // === JARVIS PERMISSIONS, VOICE CALL, FLOATING HUD & ANTIGRAVITY BRIDGE ===

    @JavascriptInterface
    public void grantAllRuntimePerms() {
        act.runOnUiThread(act::requestAllRuntimePermissions);
    }

    @JavascriptInterface
    public void requestDefaultAssistant() {
        act.runOnUiThread(act::requestDefaultAssistant);
    }

    @JavascriptInterface
    public void openSideButtonAssistantSetup() {
        act.runOnUiThread(act::openSideButtonAssistantSetup);
    }

    @JavascriptInterface
    public void setJarvisPower(boolean enabled) {
        prefs.setJarvisEnabled(enabled);
        if (enabled) {
            Intent svc = new Intent(act, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_POWER_ON_JARVIS);
            if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc);
            else act.startService(svc);
            toast("⚡ J.A.R.V.I.S. चालू हो गया!");
        } else {
            JarvisForegroundService.shutdownFromApp(act);
            toast("⏻ J.A.R.V.I.S. पूरी तरह बंद (0% बैकग्राउंड बैटरी)");
        }
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void shutdownJarvisAndExitApp() {
        JarvisForegroundService.shutdownFromApp(act);
        toast("⏻ Jarvis और ऐप बंद किए जा रहे हैं (बैटरी सेवर)");
        act.runOnUiThread(() -> {
            try {
                act.finishAndRemoveTask();
            } catch (Exception e) {
                act.finish();
            }
        });
    }

    @JavascriptInterface
    public void setWakePhraseMode(String mode) {
        prefs.setWakePhraseMode(mode);
        if (JarvisForegroundService.isServiceRunning()) {
            Intent svc = new Intent(act, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_SYNC_PREFS);
            act.startService(svc);
        }
        String label = "gemini".equalsIgnoreCase(mode) ? "Hey Gemini" : ("jarvis".equalsIgnoreCase(mode) ? "Hey Jarvis" : "Hey Gemini + Hey Jarvis");
        toast("✨ Wake Word: " + label);
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void openInAppAuth(String url, String title) {
        if (url == null || url.trim().isEmpty()) return;
        try {
            Intent i = new Intent(act, InAppAuthActivity.class);
            i.putExtra(InAppAuthActivity.EXTRA_URL, url.trim());
            i.putExtra(InAppAuthActivity.EXTRA_TITLE, (title == null || title.trim().isEmpty()) ? "Jarvis Sign-In" : title.trim());
            act.startActivity(i);
        } catch (Exception e) {
            toast("In-App Auth error: " + e.getMessage());
        }
    }

    @JavascriptInterface
    public void triggerAssistantPopupNow() {
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_ASSISTANT_TRIGGER);
        svc.putExtra("from_voice_session", false);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc);
        else act.startService(svc);
    }

    @JavascriptInterface
    public void setAutoBankShield(boolean enabled) {
        prefs.setAutoBankShieldEnabled(enabled);
        toast(enabled ? "🛡️ Auto Bank Shield ON (Paytm/GPay खुलते ही सुरक्षित पॉज़)" : "Auto Bank Shield OFF");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void setAutoRestoreAccOnBankExit(boolean enabled) {
        prefs.setAutoRestoreAccOnBankExit(enabled);
        toast(enabled
                ? "🔄 Paytm बंद होते ही Accessibility Auto-Restore चालू!"
                : "🔄 Bank Exit Auto-Restore बंद किया गया।");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void setKeepAccessibilityAutoOn(boolean enabled) {
        prefs.setKeepAccessibilityAutoOn(enabled);
        if (enabled) JarvisForegroundService.tryAutoRestoreAccessibilityFromResume(act);
        toast(enabled
                ? "🛡️ Accessibility Auto-On Guard ON (ऑफ होते ही खुद रिकवर करेगा)"
                : "🛡️ Accessibility Auto-On Guard OFF");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void setAutoSpeakAlerts(boolean enabled) {
        prefs.setAutoSpeakAlerts(enabled);
        toast(enabled ? "🔊 Auto-Speak Alerts ON" : "🔇 Auto-Speak Alerts OFF (सिर्फ पूछने पर बोलेगा)");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void setBankShieldDisableAccessibility(boolean enabled) {
        prefs.setBankShieldDisableAccessibility(enabled);
        toast(enabled
                ? "🛡️ Paytm खुलने पर Accessibility + Overlay दोनों पॉज़ होंगे।"
                : "🛡️ Overlay-Only Mode: Paytm खुलने पर Accessibility ON ही रहेगी।");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void extractApiFromBrowser(String providerOrUrl) {
        try {
            String raw = providerOrUrl == null ? "" : providerOrUrl.trim();
            JSONObject args = new JSONObject();
            if (raw.startsWith("http://") || raw.startsWith("https://")) args.put("url", raw);
            else args.put("provider", raw);
            args.put("save_key", true);
            JarvisForegroundService.executeAssistantDeviceCmd(act, "extract_api_from_browser", args);
        } catch (Exception e) {
            toast("API Extract त्रुटि: " + e.getMessage());
        }
    }

    @JavascriptInterface
    public void enterBankSafeModeNow() {
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_ENTER_BANK_SAFE_MODE);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc);
        else act.startService(svc);
    }

    @JavascriptInterface
    public void launchSafeBankApp(String pkgOrName) {
        final String target = (pkgOrName == null || pkgOrName.trim().isEmpty()) ? "net.one97.paytm" : pkgOrName.trim();
        JarvisAccessibilityService.disableForBankMode();
        if (JarvisForegroundService.isServiceRunning()) {
            Intent svc = new Intent(act, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_SAFE_LAUNCH_BANK_APP);
            svc.putExtra("pkg", target);
            act.startService(svc);
            toast("🏦 Accessibility, Overlay व Mic पॉज़ करके खोल रहे हैं...");
        } else {
            launchDirectBankCleanAsync(target, "🏦 Clean Mode में Paytm/UPI खुल रहा है...");
        }
    }

    @JavascriptInterface
    public void launchBankNuclearSafe(String pkgOrName) {
        final String target = (pkgOrName == null || pkgOrName.trim().isEmpty()) ? "net.one97.paytm" : pkgOrName.trim();
        prefs.setJarvisEnabled(false);
        prefs.setBankSafePaused(true);
        JarvisAccessibilityService.disableForBankMode();
        if (JarvisForegroundService.isServiceRunning()) {
            Intent svc = new Intent(act, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_SHUTDOWN_FOR_BANK_APP);
            svc.putExtra("pkg", target);
            act.startService(svc);
            toast("💣 Jarvis 100% बंद हो रहा है — Paytm बिल्कुल साफ़ खुलेगा...");
        } else {
            launchDirectBankCleanAsync(target, "💣 Jarvis पहले से बंद है — Paytm फ्रेश टास्क में खुल रहा है...");
        }
    }

    @JavascriptInterface
    public void openAppInfoSettings(String pkg) {
        try {
            String cleanPkg = (pkg == null || pkg.trim().isEmpty()) ? "net.one97.paytm" : pkg.trim();
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + cleanPkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
            toast("🧹 'Force Stop' दबाकर Paytm को फ्रेश रीस्टार्ट करें (अगर पुराना एरर अटका हो)।");
        } catch (Exception e) {
            toast("App Info error: " + e.getMessage());
        }
    }

    private void launchDirectBankCleanAsync(final String pkgTarget, final String statusMsg) {
        new Thread(() -> {
            for (int i = 0; i < 12 && JarvisAccessibilityService.isSystemAccessibilityActive(act); i++) {
                try { Thread.sleep(100); } catch (InterruptedException ignored) { break; }
            }
            try { Thread.sleep(180); } catch (InterruptedException ignored) {}
            final java.util.List<String> otherAcc = JarvisAccessibilityService.getOtherEnabledAccessibilityServiceLabels(act);
            act.runOnUiThread(() -> {
                try {
                    Intent launch = act.getPackageManager().getLaunchIntentForPackage(pkgTarget);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        act.startActivity(launch);
                        if (!otherAcc.isEmpty()) {
                            toast("⚠️ अन्य Accessibility चालू है (" + String.join(", ", otherAcc) + ") — Paytm इसे भी ब्लॉक कर सकता है!");
                        } else {
                            toast(statusMsg);
                        }
                    } else {
                        toast("ऐप इंस्टॉल नहीं मिला: " + pkgTarget);
                    }
                } catch (Exception e) {
                    toast("ऐप खोलने में त्रुटि: " + e.getMessage());
                }
            });
        }, "jarvis-bank-launch").start();
    }

    @JavascriptInterface
    public void exitBankSafeModeNow() {
        prefs.setJarvisEnabled(true);
        prefs.setBankSafePaused(false);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_EXIT_BANK_SAFE_MODE);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc);
        else act.startService(svc);
        if (!JarvisAccessibilityService.isSystemAccessibilityActive(act)) {
            openAccessibilitySettings();
        }
    }

    @JavascriptInterface
    public void openOverlaySettings() {
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
    }

    @JavascriptInterface
    public void openAccessibilitySettings() {
        JarvisForegroundService.openAccessibilitySettingsFocused(act);
    }

    @JavascriptInterface
    public void openUsageAccessSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            i.setData(Uri.parse("package:" + act.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception ignored) {
            try {
                Intent fb = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
                fb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(fb);
            } catch (Exception ignored2) {}
        }
    }

    @JavascriptInterface
    public void openNotifListenerSettings() {
        Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
    }

    @JavascriptInterface
    public void openInstallUnknownAppsSettings() {
        ApkUpdater.openUnknownSourcesSettings(act);
    }

    @JavascriptInterface
    public void openBatteryUnrestrictedSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + act.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            openBackgroundPermissions();
        }
    }

    @JavascriptInterface
    public void openAppInfoSettings() {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + act.getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
    }

    @JavascriptInterface
    public void openAllFilesPermission() {
        act.runOnUiThread(act::openAllFilesAccessSettings);
    }

    @JavascriptInterface
    public void grantNextMissingPermission() {
        boolean runtimeMissing =
            act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.CALL_PHONE) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || act.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
            || (Build.VERSION.SDK_INT >= 31 && act.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            || (Build.VERSION.SDK_INT >= 33 && (
                act.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                || act.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES) != android.content.pm.PackageManager.PERMISSION_GRANTED
                || act.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO) != android.content.pm.PackageManager.PERMISSION_GRANTED));
        if (runtimeMissing) {
            toast("⚡ सभी Run-Time Permissions Allow दबाएँ...");
            grantAllRuntimePerms();
            return;
        }
        if (!Settings.canDrawOverlays(act)) {
            toast("🫧 Floating Overlay ON करें...");
            openOverlaySettings();
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            toast("📦 Install Unknown Apps (Self-Update) Allow करें...");
            openInstallUnknownAppsSettings();
            return;
        }
        if (!act.isDefaultAssistantHeld()) {
            toast("🤖 Default Assistant में Jarvis चुनें...");
            requestDefaultAssistant();
            return;
        }
        if (!JarvisAccessibilityService.isSystemAccessibilityActive(act)) {
            toast("👆 Accessibility → Jarvis UI & Screen Control चालू करें...");
            openAccessibilitySettings();
            return;
        }
        if (!JarvisSystemController.canWriteSettings(act)) {
            toast("🔆 Modify System Settings Allow करें...");
            openWriteSettingsPermission();
            return;
        }
        if (!JarvisSystemController.hasDndAccess(act)) {
            toast("🌙 Do Not Disturb Access Allow करें...");
            openDndSettingsPermission();
            return;
        }
        if (!JarvisNotificationService.isServiceEnabled()) {
            toast("📨 Notification Access Allow करें...");
            openNotifListenerSettings();
            return;
        }
        boolean permBattery = false;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) act.getSystemService(Context.POWER_SERVICE);
            permBattery = pm != null && pm.isIgnoringBatteryOptimizations(act.getPackageName());
        } catch (Exception ignored) {}
        if (!permBattery) {
            toast("🔋 Battery Unrestricted (No Restrictions) चुनें...");
            openBatteryUnrestrictedSettings();
            return;
        }
        if (!act.isAllFilesAccessGranted()) {
            toast("📁 All Files Access Allow करें...");
            openAllFilesPermission();
            return;
        }
        if (!JarvisForegroundService.hasUsageStatsPermission(act)) {
            toast("📊 Usage Access Allow करें (Paytm बंद होते ही Accessibility Auto-Restore के लिए)...");
            openUsageAccessSettings();
            return;
        }
        toast("✅ सभी Permissions पहले से 100% ON हैं!");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void toggleFloatingOrb() {
        if (!Settings.canDrawOverlays(act)) {
            openOverlaySettings();
            return;
        }
        boolean turnOn = !JarvisForegroundService.isOverlayShowing();
        if (turnOn) prefs.setJarvisEnabled(true);
        if (!turnOn && !JarvisForegroundService.isServiceRunning()) {
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            return;
        }
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(turnOn
            ? JarvisForegroundService.ACTION_SHOW_ORB_ONLY
            : JarvisForegroundService.ACTION_HIDE_OVERLAY);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void setUiCanPopBack(boolean canPop) {
        act.setUiCanPopBack(canPop);
    }

    @JavascriptInterface
    public void setBackToOrbEnabled(boolean enabled) {
        prefs.setBackToOrbEnabled(enabled);
        toast(enabled ? "Floating Orb on Back enabled" : "Floating Orb on Back disabled");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void minimizeToOrbNow() {
        if (!Settings.canDrawOverlays(act)) {
            openOverlaySettings();
            return;
        }
        act.runOnUiThread(() -> {
            act.showFloatingOrbOnlyNow();
            act.moveTaskToBack(true);
        });
    }

    @JavascriptInterface
    public String getAdsStatusJson() {
        LevelPlayAdsManager am = act.getAdsManager();
        return am != null ? am.getStatusJson().toString() : "{}";
    }

    @JavascriptInterface
    public void watchRewardedAd() {
        LevelPlayAdsManager am = act.getAdsManager();
        if (am == null) {
            toast("Ads engine not initialized yet.");
            return;
        }
        act.runOnUiThread(() -> am.showRewarded(
            () -> {
                toast("+1 HD Cloud Boost unlocked!");
                act.emitJs("window.onRewardedAdEarned && window.onRewardedAdEarned(true," + prefs.getAdBonusCredits() + ");");
                act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            },
            () -> {
                toast("Ad is loading — please try again in a few seconds.");
                act.emitJs("window.onRewardedAdEarned && window.onRewardedAdEarned(false," + prefs.getAdBonusCredits() + ");");
            }
        ));
    }

    @JavascriptInterface
    public void showInterstitialAd() {
        LevelPlayAdsManager am = act.getAdsManager();
        if (am == null) {
            toast("Ads engine not initialized yet.");
            return;
        }
        act.runOnUiThread(() -> am.showInterstitialExplicit(() -> {
            toast("Interstitial ad is loading — retrying automatically.");
            act.emitJs("window.onAdsStatusUpdated && window.onAdsStatusUpdated(" + am.getStatusJson().toString() + ");");
        }));
    }

    @JavascriptInterface
    public void triggerNaturalAdBreak() {
        act.triggerNaturalAdBreak();
    }

    @JavascriptInterface
    public void launchAdInspector() {
        LevelPlayAdsManager am = act.getAdsManager();
        if (am != null) {
            boolean wasEnabled = prefs.isAdsTestSuiteEnabled();
            act.runOnUiThread(am::launchTestSuite);
            if (!wasEnabled) {
                toast("Test Suite enabled — if Inspector doesn't open immediately, close & reopen JARVIS once.");
            }
        }
    }

    @JavascriptInterface
    public void toggleAdsTestSuite() {
        boolean next = !prefs.isAdsTestSuiteEnabled();
        prefs.setAdsTestSuiteEnabled(next);
        LevelPlayAdsManager am = act.getAdsManager();
        if (am != null) {
            act.emitJs("window.onAdsStatusUpdated && window.onAdsStatusUpdated(" + am.getStatusJson().toString() + ");");
        }
        toast(next ? "Ads Test Suite ON (reopen app once to test networks)" : "Ads Test Suite OFF (live mode)");
    }

    @JavascriptInterface
    public void reloadAds() {
        LevelPlayAdsManager am = act.getAdsManager();
        if (am != null) {
            act.runOnUiThread(am::reloadAllAds);
            toast("Refreshing LevelPlay ad units...");
        }
    }

    @JavascriptInterface
    public void saveSponsorAdUrl(String url) {
        prefs.setSponsorAdUrl(url);
        LevelPlayAdsManager am = act.getAdsManager();
        if (am != null) {
            act.runOnUiThread(am::reloadAllAds);
        }
        toast(prefs.getSponsorAdUrl().isEmpty()
                ? "Sponsor fallback URL cleared."
                : "Sponsor Direct-Link Fallback saved & active!");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public boolean openSponsorAd(String sourceTag) {
        LevelPlayAdsManager am = act.getAdsManager();
        if (am == null) {
            toast("Ads engine not initialized yet.");
            return false;
        }
        final boolean[] ok = {false};
        act.runOnUiThread(() -> ok[0] = am.openSponsorAd(sourceTag == null ? "studio_card" : sourceTag));
        return true;
    }

    @JavascriptInterface
    public void toggleAlwaysWatchScreen() {
        boolean next = !prefs.isAlwaysWatchScreen();
        prefs.setAlwaysWatchScreen(next);
        if (JarvisForegroundService.isServiceRunning()) {
            Intent svc = new Intent(act, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_SET_ALWAYS_WATCH_SCREEN);
            svc.putExtra("enabled", next);
            if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
        }
        toast(next ? "👁️ Always-On Screen Watch चालू (Jarvis पूरे समय स्क्रीन देखेगा)!" : "👁️ Screen Watch बंद कर दिया।");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void listJarvisAccounts() {
        new Thread(() -> {
            try {
                JSONObject out = new JSONObject()
                        .put("success", true)
                        .put("accounts", prefs.getJarvisAccounts());
                act.emitJs("window.onJarvisAccountsLoaded && window.onJarvisAccountsLoaded(" + out.toString() + ");");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void addJarvisAccount(String label, String apiKey) {
        new Thread(() -> {
            JSONObject r = prefs.addJarvisAccount(label, apiKey);
            if (r.optBoolean("success", false)) {
                syncSettingsToJarvisCoreAsync();
                toast("✅ Jarvis Account जोड़ दिया गया: " + r.optString("label", ""));
            } else {
                toast("❌ " + r.optString("error", "Account add failed"));
            }
            act.emitJs("window.onJarvisAccountsLoaded && window.onJarvisAccountsLoaded(" + r.toString() + ");");
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
        }).start();
    }

    @JavascriptInterface
    public void switchJarvisAccount(String idOrKey) {
        new Thread(() -> {
            JSONObject r = prefs.switchJarvisAccount(idOrKey);
            if (r.optBoolean("success", false)) {
                syncSettingsToJarvisCoreAsync();
                if (JarvisForegroundService.isServiceRunning()) {
                    Intent svc = new Intent(act, JarvisForegroundService.class);
                    svc.setAction(JarvisForegroundService.ACTION_SWITCH_JARVIS_ACCOUNT);
                    if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
                }
                toast("🔄 Jarvis Account स्विच हो गया: " + r.optString("label", ""));
            } else {
                toast("❌ " + r.optString("error", "Switch failed"));
            }
            act.emitJs("window.onJarvisAccountsLoaded && window.onJarvisAccountsLoaded(" + r.toString() + ");");
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
        }).start();
    }

    @JavascriptInterface
    public void deleteJarvisAccount(String idOrKey) {
        new Thread(() -> {
            JSONObject r = prefs.deleteJarvisAccount(idOrKey);
            syncSettingsToJarvisCoreAsync();
            toast("🗑️ Jarvis Account हटाया गया");
            act.emitJs("window.onJarvisAccountsLoaded && window.onJarvisAccountsLoaded(" + r.toString() + ");");
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
        }).start();
    }

    @JavascriptInterface
    public void startTurboScreenWatch() {
        prefs.setAlwaysWatchScreen(true);
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_START_TURBO_SCREEN_WATCH);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void toggleWakeWord() {
        if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            grantAllRuntimePerms();
            return;
        }
        boolean next = !prefs.isWakeWordEnabled();
        prefs.setWakeWordEnabled(next);
        if (next) prefs.setJarvisEnabled(true);
        if (!next && !JarvisForegroundService.isServiceRunning()) {
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            return;
        }
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_TOGGLE_WAKE_WORD);
        svc.putExtra("enabled", next);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void startLiveVoiceCall(boolean speakerMode) {
        if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            grantAllRuntimePerms();
            return;
        }
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_START_LIVE_CALL);
        svc.putExtra("speaker_call", speakerMode);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void stopLiveVoiceCall() {
        if (!JarvisForegroundService.isServiceRunning()) return;
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_STOP_LIVE_CALL);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void startLiveVideoCall(boolean frontCamera) {
        if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED
                || act.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            grantAllRuntimePerms();
            return;
        }
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_START_LIVE_VIDEO_CALL);
        svc.putExtra("front", frontCamera);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void toggleCameraVideo() {
        if (act.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            grantAllRuntimePerms();
            return;
        }
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_TOGGLE_CAMERA_VIDEO);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void flipCameraVideo() {
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_FLIP_CAMERA_VIDEO);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void toggleCallMute() {
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_TOGGLE_CALL_MUTE);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void toggleCallSpeaker() {
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_TOGGLE_SPEAKER);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void sendLiveText(String text) {
        if (text == null || text.trim().isEmpty()) return;
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_SEND_LIVE_TEXT);
        svc.putExtra("text", text.trim());
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void triggerLivePushToTalk() {
        if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            grantAllRuntimePerms();
            return;
        }
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_PUSH_TO_TALK);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void switchLiveVoice(String voiceName) {
        if (voiceName == null || voiceName.trim().isEmpty()) return;
        prefs.setJarvisVoiceName(voiceName.trim());
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_SWITCH_LIVE_VOICE);
        svc.putExtra("voiceName", voiceName.trim());
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void setDirectAgyVoiceMode(boolean enabled) {
        prefs.setDirectAgyVoiceMode(enabled);
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_SET_DIRECT_AGY_MODE);
        svc.putExtra("enabled", enabled);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
        toast(enabled
                ? "🪐 Direct AGY Voice ON — अब आपकी आवाज़ सीधे agy से बात करेगी!"
                : "🤖 Normal Jarvis Live Mode सक्रिय!");
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @JavascriptInterface
    public void startDirectAgyVoiceCall() {
        if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            grantAllRuntimePerms();
            return;
        }
        prefs.setJarvisEnabled(true);
        prefs.setDirectAgyVoiceMode(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_START_LIVE_CALL);
        svc.putExtra("speaker_call", false);
        svc.putExtra("direct_agy", true);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
    }

    @JavascriptInterface
    public void checkAntiGravityStatus() {
        checkAntiGravityStatusMode(false);
    }

    @JavascriptInterface
    public void refreshAntiGravityStatusForce() {
        checkAntiGravityStatusMode(true);
    }

    private void checkAntiGravityStatusMode(boolean forceRefresh) {
        new Thread(() -> {
            String qs = forceRefresh ? "?refresh=1" : "";
            HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/antigravity/status" + qs, null, forceRefresh ? 12000 : 5000);
            try {
                JSONObject o = (r.ok && r.body != null) ? new JSONObject(r.body)
                    : new JSONObject().put("installed", false).put("connected", false).put("error", "Termux लोडर (8080) बंद है");
                prefs.setAntiGravityConnected(o.optBoolean("connected", false));
                act.emitJs("window.onAgyStatus && window.onAgyStatus(" + o.toString() + ");");
            } catch (Exception ignored) {}
            fetchAndEmitAgyAccounts();
        }).start();
    }

    @JavascriptInterface
    public void fetchAntiGravityUsage() {
        toast("📊 Quota चेक हो रहा है...");
        new Thread(() -> {
            HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/antigravity/usage", null, 16000);
            try {
                JSONObject o = (r.ok && r.body != null) ? new JSONObject(r.body) : new JSONObject().put("success", false).put("usage", "Unavailable");
                act.emitJs("window.onAgyUsage && window.onAgyUsage(" + o.toString() + ");");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void warmupAntiGravity(String cwd, String model, String effort) {
        if (model != null && !model.trim().isEmpty()) prefs.setAgyModel(model);
        if (effort != null && !effort.trim().isEmpty()) prefs.setAgyEffort(effort);
        new Thread(() -> {
            try {
                JSONObject req = new JSONObject()
                        .put("cwd", cwd == null ? "" : cwd)
                        .put("model", prefs.getAgyModel())
                        .put("effort", prefs.getAgyEffort());
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/antigravity/warm", null, req.toString(), 40000);
                if (r.ok && r.body != null) {
                    act.emitJs("window.onAgyWarmState && window.onAgyWarmState(" + r.body + ");");
                }
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void resetAntiGravitySession() {
        new Thread(() -> {
            HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/antigravity/session/reset", null, "{}", 5000);
            toast("🆕 नया AntiGravity सेशन तैयार!");
            checkAntiGravityStatusMode(false);
        }).start();
    }

    @JavascriptInterface
    public void checkAntiGravityAccounts() {
        new Thread(this::fetchAndEmitAgyAccounts).start();
    }

    private void fetchAndEmitAgyAccounts() {
        try {
            HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/antigravity/accounts", null, 8000);
            JSONObject o = (r.ok && r.body != null) ? new JSONObject(r.body)
                    : new JSONObject().put("success", false).put("accounts", new JSONArray());
            act.emitJs("window.onAgyAccountsLoaded && window.onAgyAccountsLoaded(" + o.toString() + ");");
        } catch (Exception ignored) {}
    }

    @JavascriptInterface
    public void openWriteSettingsPermission() {
        JarvisSystemController.openWriteSettingsPermission(act);
    }

    @JavascriptInterface
    public void openDndSettingsPermission() {
        JarvisSystemController.openDndSettingsPermission(act);
    }

    @JavascriptInterface
    public void runQuickSystemSetting(String setting, String val, int amount) {
        new Thread(() -> {
            JSONObject r = JarvisSystemController.executeSetting(act, setting, val, amount);
            toast(r.optString("message", r.optString("error", "सेटिंग अपडेट हुई")));
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
        }).start();
    }

    @JavascriptInterface
    public String getDynamicSkillsJson() {
        return JarvisDynamicSkillEngine.loadAll(act).toString();
    }

    @JavascriptInterface
    public void saveDynamicSkillJson(String json) {
        new Thread(() -> {
            try {
                JSONObject spec = new JSONObject(json);
                JSONObject r = JarvisForegroundService.executeAssistantDeviceCmd(act, "manage_dynamic_skill", spec.put("action", "add"));
                if (!r.has("success")) r = JarvisDynamicSkillEngine.addOrUpdateSkill(act, spec);
                toast(r.optString("message", r.optString("error", "Skill updated")));
                act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            } catch (Exception e) {
                toast("Skill save error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void installGithubSkillToApp(String query) {
        toast("🔍 GitHub Skill खोजी व लोड हो रही है...");
        new Thread(() -> {
            try {
                JSONObject r = JarvisForegroundService.executeAssistantDeviceCmd(act, "manage_dynamic_skill",
                        new JSONObject().put("action", "install_github_skill").put("query", query));
                if (!r.has("success")) {
                    r = JarvisDynamicSkillEngine.installFromGitHubCatalog(act, prefs.getTermuxHttpUrl(), query);
                }
                toast(r.optString("message", r.optString("error", "Done")));
                act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            } catch (Exception e) {
                toast("Install error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void runDynamicSkillNow(String idOrName) {
        new Thread(() -> {
            try {
                JSONObject r = JarvisForegroundService.executeAssistantDeviceCmd(act, "manage_dynamic_skill",
                        new JSONObject().put("action", "run").put("id", idOrName));
                if (!r.has("success")) {
                    JSONObject sk = JarvisDynamicSkillEngine.findSkill(act, idOrName);
                    r = sk != null ? JarvisDynamicSkillEngine.executeSkill(act, sk) : new JSONObject().put("error", "Skill not found");
                }
                toast(r.optString("message", r.optString("error", "Skill finished")));
            } catch (Exception e) {
                toast("Skill run error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void deleteDynamicSkill(String idOrName) {
        new Thread(() -> {
            JSONObject r = JarvisDynamicSkillEngine.removeSkill(act, idOrName);
            toast(r.optString("message", r.optString("error", "Removed")));
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
        }).start();
    }

    @JavascriptInterface
    public void connectAntiGravityBrowser() {
        toast("🪐 Chrome में Google Sign-In खुल रहा है (कोड ऑटो-सबमिट होगा)...");
        new Thread(() -> {
            try {
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(act, "antigravity_task",
                        new JSONObject().put("action", "enable_or_login"));
                String msg = res.optString("message", res.optString("error", ""));
                if (!msg.isEmpty()) toast(msg);
                checkAntiGravityStatus();
            } catch (Exception e) {
                toast("AntiGravity Connect error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void addAntiGravityAccount() {
        toast("➕ नया AntiGravity Google अकाउंट जुड़ने के लिए Chrome खुल रहा है...");
        new Thread(() -> {
            try {
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(act, "antigravity_task",
                        new JSONObject().put("action", "add_account"));
                String msg = res.optString("message", res.optString("error", ""));
                if (!msg.isEmpty()) toast(msg);
                checkAntiGravityStatus();
            } catch (Exception e) {
                toast("Add Account error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void switchAntiGravityAccount(String accountId) {
        if (accountId == null || accountId.trim().isEmpty()) return;
        new Thread(() -> {
            try {
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(act, "antigravity_task",
                        new JSONObject().put("action", "switch_account").put("account", accountId.trim()));
                String msg = res.optString("message", res.optString("error", "Switched"));
                toast(msg);
                checkAntiGravityStatus();
                act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            } catch (Exception e) {
                toast("Switch error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void deleteAntiGravityAccount(String accountId) {
        if (accountId == null || accountId.trim().isEmpty()) return;
        new Thread(() -> {
            try {
                HttpJson.Resp r = HttpJson.request("DELETE",
                        prefs.getTermuxHttpUrl() + "/api/antigravity/accounts/" + Uri.encode(accountId.trim()),
                        null, null, null, 8000);
                toast(r.ok ? "अकाउंट सूची से हटाया गया" : ("Delete त्रुटि: " + r.error));
                fetchAndEmitAgyAccounts();
            } catch (Exception e) {
                toast("Delete error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void startUniversalScreenTask(String app, String goal) {
        new Thread(() -> {
            try {
                JSONObject r = JarvisForegroundService.executeAssistantDeviceCmd(act, "universal_screen_agent",
                        new JSONObject().put("app", app == null ? "" : app).put("goal", goal == null ? "" : goal));
                toast(r.optString("message", r.optString("error", "Automation started")));
            } catch (Exception e) {
                toast("Automation error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void openJarvisOsCoder() {
        act.runOnUiThread(() -> {
            try {
                Intent li = act.getPackageManager().getLaunchIntentForPackage("com.israil.jarvisos");
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(li);
                    return;
                }
            } catch (Exception ignored) {}
            toast("JarvisOS app install nahi hai — Website / Download se JarvisOS install karein.");
        });
    }

    @JavascriptInterface
    public void sendToJarvisOsCoder(String prompt, boolean openUi) {
        new Thread(() -> {
            try {
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(act, "jarvis_os_task",
                        new JSONObject().put("prompt", prompt == null ? "" : prompt).put("open_ui", openUi));
                String msg = res.optString("message", res.optString("error", "JarvisOS Coder ko command bhej di!"));
                toast(msg);
                act.emitJs("window.onAgyPreview && window.onAgyPreview(" + JSONObject.quote(msg) + ", false);");
            } catch (Exception e) {
                toast("JarvisOS dispatch error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void runAntiGravityTask(String prompt, boolean autoRebuildApk) {
        runAntiGravityTaskWithAgent(prompt, "", "", autoRebuildApk);
    }

    @JavascriptInterface
    public void startGameAgent(String gameName, String goal, boolean singleMove) {
        prefs.setJarvisEnabled(true);
        if (!JarvisForegroundService.isServiceRunning()) {
            Intent svc = new Intent(act, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_GAME_START);
            svc.putExtra("game", gameName == null ? "" : gameName.trim());
            svc.putExtra("goal", goal == null ? "" : goal.trim());
            svc.putExtra("single_move", singleMove);
            if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc);
            else act.startService(svc);
            toast("🎮 Jarvis गेम इंजन शुरू हो रहा है...");
            act.emitJs("window.refreshState && window.refreshState();");
            return;
        }
        new Thread(() -> {
            JSONObject r = JarvisForegroundService.runGameControlAction(
                    singleMove ? "play_one_move" : "start_play",
                    gameName == null ? "" : gameName.trim(),
                    goal == null ? "" : goal.trim());
            String msg = r.optBoolean("success", false)
                    ? r.optString("message", "🎮 गेम शुरू!")
                    : r.optString("error", "गेम शुरू करने में दिक्कत आई।");
            toast(msg);
            act.emitJs("window.refreshState && window.refreshState();");
        }).start();
    }

    @JavascriptInterface
    public void stopGameAgent() {
        new Thread(() -> {
            JarvisForegroundService.runGameControlAction("stop_play", "", "");
            toast("🛑 गेम असिस्टेंट रोक दिया गया।");
            act.emitJs("window.refreshState && window.refreshState();");
        }).start();
    }

    private void ensureJarvisRunningAsync(Runnable action) {
        if (JarvisForegroundService.isServiceRunning()) {
            new Thread(action).start();
            return;
        }
        prefs.setJarvisEnabled(true);
        Intent svc = new Intent(act, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_POWER_ON_JARVIS);
        if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(svc); else act.startService(svc);
        new Thread(() -> {
            for (int i = 0; i < 20 && !JarvisForegroundService.isServiceRunning(); i++) {
                try { Thread.sleep(80); } catch (InterruptedException ignored) { break; }
            }
            action.run();
        }).start();
    }

    @JavascriptInterface
    public void sendGameTacticalOrder(String cmd) {
        new Thread(() -> {
            JSONObject r = JarvisForegroundService.runGameControlAction("tactical_order", "", cmd == null ? "" : cmd);
            if (!r.optBoolean("success", false)) {
                toast(r.optString("error", r.optString("message", "पहले गेम शुरू करें")));
            }
        }).start();
    }

    @JavascriptInterface
    public void runAntiGravityTaskWithAgent(String prompt, String agent, String cwd, boolean autoRebuildApk) {
        runAntiGravityTaskAdvanced(prompt, agent, cwd, prefs.getAgyModel(), prefs.getAgyEffort(), false, autoRebuildApk);
    }

    @JavascriptInterface
    public void runAntiGravityTaskAdvanced(String prompt, String agent, String cwd, String model, String effort, boolean newSession, boolean autoRebuildApk) {
        if (prompt == null || prompt.trim().isEmpty()) return;
        String cleanAgent = agent == null ? "" : agent.trim();
        String cleanCwd = cwd == null ? "" : cwd.trim();
        String cleanModel = (model == null || model.trim().isEmpty()) ? prefs.getAgyModel() : model.trim();
        String cleanEffort = (effort == null || effort.trim().isEmpty()) ? prefs.getAgyEffort() : effort.trim();
        prefs.setAgyModel(cleanModel);
        prefs.setAgyEffort(cleanEffort);
        String pTrim = prompt.trim();
        ensureJarvisRunningAsync(() -> JarvisForegroundService.sendToAntiGravity(
                pTrim, cleanAgent, cleanCwd, cleanModel, cleanEffort, newSession, autoRebuildApk));
    }

    @JavascriptInterface
    public void triggerSelfRebuildApk() {
        toast("Termux में नया APK बन रहा है...");
        new Thread(() -> {
            HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/self-update/build", null, "{}", 120000);
            if (!r.ok) {
                toast("Self-Build त्रुटि: " + r.error);
            }
        }).start();
    }

    @JavascriptInterface
    public void downloadAndInstallUpdate(String relOrFullUrl) {
        String url = (relOrFullUrl != null && relOrFullUrl.startsWith("http"))
            ? relOrFullUrl
            : (prefs.getTermuxHttpUrl() + (relOrFullUrl != null && !relOrFullUrl.isEmpty() ? relOrFullUrl : "/apk/jarvis-latest.apk"));
        ApkUpdater.downloadAndInstall(act, url, new ApkUpdater.Callback() {
            @Override public void onProgress(int pct, String msg) {
                act.emitJs("window.onApkUpdateProgress && window.onApkUpdateProgress(" + pct + "," + JSONObject.quote(msg) + ");");
            }
            @Override public void onDone(boolean ok, String msg) {
                if ("NEED_INSTALL_PERMISSION".equals(msg)) {
                    act.runOnUiThread(() -> {
                        toast("पहले Unknown Apps इंस्टॉल परमिशन चालू करें");
                        ApkUpdater.openUnknownSourcesSettings(act);
                    });
                    return;
                }
                act.emitJs("window.onApkUpdateProgress && window.onApkUpdateProgress(" + (ok ? 100 : -1) + "," + JSONObject.quote(msg) + ");");
            }
        });
    }

    @JavascriptInterface
    public void syncUiFromTermux() {
        prefs.setLiveBundleUrl(prefs.getTermuxHttpUrl() + "/api/self-update/ui");
        syncLiveBundleNow();
    }

    @JavascriptInterface
    public void generateContentFormat(int format, String topic) {
        new Thread(() -> {
            StoryScript sc = StoryScript.generateForContentFormat(prefs, format, topic);
            currentScript = sc;
            act.emitJs("window.onTrendApplied && window.onTrendApplied(" + JSONObject.quote(sc.title) + ");");
        }).start();
    }

    @JavascriptInterface
    public void placePhoneCall(String target) {
        ensureJarvisRunningAsync(() -> JarvisForegroundService.runVoiceCommandText("call " + target));
    }

    @JavascriptInterface
    public void placePhoneCallWithMessage(String target, String message) {
        ensureJarvisRunningAsync(() -> {
            JSONObject a = new JSONObject();
            try {
                a.put("target", target == null ? "" : target.trim());
                a.put("message", message == null ? "" : message.trim());
            } catch (Exception ignored) {}
            JarvisForegroundService.executeAssistantDeviceCmd(act, "place_phone_call", a);
        });
    }

    @JavascriptInterface
    public void answerPhoneCall() {
        ensureJarvisRunningAsync(() -> JarvisForegroundService.answerIncomingPhoneCallNow());
    }

    @JavascriptInterface
    public void openUrl(String url) {
        try {
            if (url == null || url.trim().isEmpty()) return;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Exception e) {
            toast("लिंक नहीं खुल सका: " + e.getMessage());
        }
    }

    @JavascriptInterface
    public void copyText(String txt) {
        act.runOnUiThread(() -> {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Auto2D", txt));
            toast("कॉपी हो गया!");
        });
    }

    @JavascriptInterface
    public void pickLiveFolder() {
        act.runOnUiThread(act::launchSafFolderPicker);
    }

    @JavascriptInterface
    public void syncLiveBundleNow() {
        new Thread(() -> {
            String msg = act.performHotSync();
            act.runOnUiThread(() -> {
                toast(msg);
                act.loadStudioUi();
            });
        }).start();
    }

    @JavascriptInterface
    public void resetBuiltInUi() {
        act.runOnUiThread(() -> {
            act.clearLiveBundle();
            toast("Built-in UI रीस्टोर हो गया");
            act.loadStudioUi();
        });
    }

    @JavascriptInterface
    public void clearLogs() {
        prefs.clearLogs();
    }

    @JavascriptInterface
    public void toast(String msg) {
        act.runOnUiThread(() -> Toast.makeText(act, msg, Toast.LENGTH_SHORT).show());
    }

    @JavascriptInterface
    public void openBackgroundPermissions() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Intent alarmIntent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + act.getPackageName()));
                alarmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(alarmIntent);
                return;
            }
        } catch (Exception ignored) {}
        try {
            Intent bat = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            bat.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(bat);
        } catch (Exception e) {
            toast("Settings से Battery 'Unrestricted' सेट करें");
        }
    }

    @JavascriptInterface
    public void scanLiveTrends(String geo) {
        if (geo != null && !geo.trim().isEmpty()) prefs.setTrendGeo(geo.trim());
        new Thread(() -> {
            java.util.List<TrendRadar.TrendItem> items = TrendRadar.fetchLiveTrends(prefs, prefs.getTrendGeo());
            JSONArray arr = new JSONArray();
            for (TrendRadar.TrendItem ti : items) {
                try {
                    arr.put(new JSONObject()
                        .put("topic", ti.topic)
                        .put("traffic", ti.traffic)
                        .put("source", ti.source)
                        .put("theme", ti.suggestedTheme));
                } catch (Exception ignored) {}
            }
            act.emitJs("window.onTrendsLoaded && window.onTrendsLoaded(" + arr.toString() + ");");
        }).start();
    }

    @JavascriptInterface
    public void applyTrendTopic(String topic, int theme) {
        new Thread(() -> {
            StoryScript sc = TrendRadar.buildScriptForTrend(prefs, topic, theme);
            currentScript = sc;
            act.emitJs("window.onTrendApplied && window.onTrendApplied(" + JSONObject.quote(sc.title) + ");");
        }).start();
    }

    @JavascriptInterface
    public void fetchGoogleModels(String keyOverride) {
        if (keyOverride != null && !keyOverride.trim().isEmpty()) {
            prefs.setGeminiKey(keyOverride.trim());
        }
        new Thread(() -> {
            String jsonArr = TrendRadar.fetchAvailableGoogleModels(prefs);
            act.emitJs("window.onGoogleModelsFetched && window.onGoogleModelsFetched(" + jsonArr + ");");
        }).start();
    }

    @JavascriptInterface
    public void fetchProviderModels(String providerId, String baseUrl, String apiKey) {
        new Thread(() -> {
            JSONArray arr = AiProviderClient.fetchModels(prefs, providerId, baseUrl, apiKey);
            try {
                JSONObject out = new JSONObject()
                    .put("provider", providerId == null ? "gemini" : providerId)
                    .put("models", arr);
                act.emitJs("window.onProviderModelsFetched && window.onProviderModelsFetched(" + out.toString() + ");");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void testAiProvider(String providerId, String baseUrl, String apiKey, String model) {
        toast("🧪 AI Provider टेस्ट हो रहा है...");
        new Thread(() -> {
            JSONObject r = AiProviderClient.testProvider(prefs, providerId, baseUrl, apiKey, model);
            act.emitJs("window.onAiProviderTestResult && window.onAiProviderTestResult(" + r.toString() + ");");
        }).start();
    }

    @JavascriptInterface
    public String getPersistentMemoriesJson() {
        return prefs.recallMemoryEntries("").toString();
    }

    @JavascriptInterface
    public String searchPersistentMemories(String query) {
        return prefs.recallMemoryEntries(query == null ? "" : query).toString();
    }

    @JavascriptInterface
    public String deletePersistentMemory(String idOrQuery) {
        String s = idOrQuery == null ? "" : idOrQuery.trim();
        if (s.matches("^\\d+$")) {
            prefs.getMemoryDb().deleteFactById(Long.parseLong(s));
            return new JSONObject().toString();
        }
        return prefs.forgetMemoryEntry(s).toString();
    }

    @JavascriptInterface
    public void togglePinMemory(long id) {
        prefs.getMemoryDb().togglePinById(id);
    }

    @JavascriptInterface
    public String getPersistentChatHistoryJson() {
        return prefs.getPersistentChatArray().toString();
    }

    @JavascriptInterface
    public String savePersistentMemory(String fact) {
        JSONObject res = prefs.saveMemoryEntry("facts", "", fact);
        try {
            JarvisForegroundService.executeAssistantDeviceCmd(act, "jarvis_memory",
                    new JSONObject().put("action", "save").put("fact", fact == null ? "" : fact));
        } catch (Exception ignored) {}
        act.emitJs("window.refreshStudioState && window.refreshStudioState();");
        return res.toString();
    }

    @JavascriptInterface
    public void wakeAndReconnectCore() {
        toast("🔄 Termux / AntiGem Core (8080) चेक व चालू किया जा रहा है...");
        new Thread(() -> {
            String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, true);
            coreHttpOnlineCached = !base.isEmpty();
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            if (!base.isEmpty()) {
                loadMcpConnectors();
                toast("✅ Termux Core (" + base + ") ऑनलाइन है!");
            } else {
                String payload = "{\"success\":false,\"mode\":\"termux_offline_helper\",\"error\":\"Termux/AntiGem Server (:8080) बंद है।\"}";
                act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + payload + ");");
            }
        }).start();
    }

    @JavascriptInterface
    public void launchHostAppForCore() {
        try {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Start Jarvis Core", "cd ~/projects/jarvis-core && bash daemon.sh start"));
            }
        } catch (Exception ignored) {}
        String[] pkgs = new String[]{"ai.antigem", "com.termux"};
        for (String pkg : pkgs) {
            try {
                Intent li = act.getPackageManager().getLaunchIntentForPackage(pkg);
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(li);
                    toast("📋 कमांड कॉपी हो गई — " + ("ai.antigem".equals(pkg) ? "AntiGem" : "Termux") + " खुल रहा है!");
                    return;
                }
            } catch (Exception ignored) {}
        }
        toast("📋 कमांड क्लिपबोर्ड पर कॉपी हो गई: cd ~/projects/jarvis-core && bash daemon.sh start");
    }

    private void syncStandaloneMcpsToCore(String baseUrl) {
        try {
            JSONArray saved = prefs.getStandaloneMcpsArray();
            for (int i = 0; i < saved.length(); i++) {
                JSONObject item = saved.optJSONObject(i);
                if (item == null || !item.optBoolean("dirtySync", false)) continue;
                HttpJson.Resp r = HttpJson.postJson(baseUrl + "/api/mcp/connectors", null, item.toString(), 6000);
                if (r.ok) {
                    item.put("dirtySync", false);
                    prefs.saveStandaloneMcp(item);
                }
            }
        } catch (Exception ignored) {}
    }

    private JSONArray buildStandaloneCatalogJsonArray() {
        String[][] catalog = new String[][]{
                {"jarvis_os", "JarvisOS IDE & 26,888+ MCPs (Companion MCP)", "dev", "mcp://com.israil.jarvisos.mcp.provider", "", "X-Companion-Sig", "", "Mutual local MCP link to JarvisOS APK (Coding, Terminal, 26,888+ MCPs, Video Engine & Social Auto)"},
                {"github", "GitHub", "dev", "https://api.githubcopilot.com/mcp/", "https://github.com/settings/tokens/new?scopes=repo,read:user&description=JARVIS%20Assistant", "Authorization", "Bearer ", "Repos, PRs, Issues & Code Search via GitHub MCP"},
                {"vercel", "Vercel", "dev", "https://mcp.vercel.com/", "https://vercel.com/account/tokens", "Authorization", "Bearer ", "Deployments, projects & build logs"},
                {"notion", "Notion", "productivity", "https://mcp.notion.com/mcp", "https://www.notion.so/my-integrations", "Authorization", "Bearer ", "Search, read & create Notion pages, docs and databases"},
                {"linear", "Linear", "productivity", "https://mcp.linear.app/mcp", "https://linear.app/settings/api", "Authorization", "Bearer ", "Create & track Linear issues, cycles and project roadmaps"},
                {"figma", "Figma", "design", "https://mcp.figma.com/mcp", "https://www.figma.com/developers/api#access-tokens", "Authorization", "Bearer ", "Inspect Figma frames, components & design tokens"},
                {"canva", "Canva", "design", "https://mcp.canva.com/mcp", "https://www.canva.com/developers/", "Authorization", "Bearer ", "Generate & edit Canva designs, decks & graphics"},
                {"supabase", "Supabase", "dev", "https://mcp.supabase.com/mcp", "https://supabase.com/dashboard/account/tokens", "Authorization", "Bearer ", "Manage Postgres tables, SQL & Edge Functions"},
                {"stripe", "Stripe", "business", "https://mcp.stripe.com", "https://dashboard.stripe.com/apikeys", "Authorization", "Bearer ", "Manage Stripe payments, customers & invoices"},
                {"atlassian", "Atlassian", "productivity", "https://mcp.atlassian.com/v1/mcp", "https://id.atlassian.com/manage-profile/security/api-tokens", "Authorization", "Bearer ", "Jira tickets & Confluence documentation"},
                {"sentry", "Sentry", "dev", "https://mcp.sentry.dev/mcp", "https://sentry.io/settings/account/api/auth-tokens/", "Authorization", "Bearer ", "Inspect app crashes, stack traces & issues"},
                {"context7", "Context7 Docs", "dev", "https://mcp.context7.com/mcp", "", "Authorization", "Bearer ", "Live up-to-date library docs (Zero-Auth Open MCP)"},
                {"cloudflare_docs", "Cloudflare Docs", "dev", "https://docs.mcp.cloudflare.com/mcp", "", "Authorization", "Bearer ", "Cloudflare Workers, R2 & Pages docs (Zero-Auth Open MCP)"},
                {"stitch", "Google Stitch", "design", "https://stitch.googleapis.com/mcp", "https://stitch.withgoogle.com/", "X-Goog-Api-Key", "", "AI UI screen & design system builder by Google"},
                {"slack_mcp", "Slack", "productivity", "https://mcp.slack.com/mcp", "https://api.slack.com/apps", "Authorization", "Bearer ", "Read channels, search threads & send Slack workspace messages"},
                {"intercom", "Intercom", "business", "https://mcp.intercom.com/mcp", "https://app.intercom.com/", "Authorization", "Bearer ", "Search customer conversations, contacts & support tickets"},
                {"zapier", "Zapier MCP", "productivity", "https://mcp.zapier.com/api/mcp/mcp", "https://zapier.com/", "Authorization", "Bearer ", "Connect & automate 8,000+ apps via Zapier Actions"},
                {"apify", "Apify Actors", "search", "https://mcp.apify.com", "https://console.apify.com/account/integrations", "Authorization", "Bearer ", "Run 4,000+ cloud web scrapers & crawlers"},
                {"tavily", "Tavily Search", "search", "https://mcp.tavily.com/mcp", "https://app.tavily.com/", "Authorization", "Bearer ", "Real-time AI web search, news & webpage extraction"},
                {"fal", "fal.ai Video MCP", "design", "https://mcp.fal.ai/mcp-relay", "https://fal.ai/dashboard/keys", "Authorization", "Bearer ", "1-Click OAuth AI Video Generation (Wan2.1, Kling, Veo, LTX)"},
                {"replicate", "Replicate Video MCP", "design", "https://mcp.replicate.com/mcp", "https://replicate.com/account/api-tokens", "Authorization", "Bearer ", "1-Click OAuth Replicate Cloud AI Video & Models MCP"},
                {"runway", "Runway Gen-4 MCP", "design", "https://mcp.runwayml.com/mcp", "https://app.runwayml.com/settings/api-keys", "Authorization", "Bearer ", "1-Click OAuth Runway Gen-4 / Act-One AI Video MCP"},
                {"higgsfield", "Higgsfield Video MCP", "design", "https://mcp.higgsfield.ai/mcp", "https://higgsfield.ai/", "Authorization", "Bearer ", "1-Click OAuth Cinematic Camera & Viral Reels AI Video MCP"},
                {"apipod", "ApiPod Video MCP", "design", "https://api.apipod.ai/mcp", "https://apipod.ai/", "Authorization", "Bearer ", "1-Click OAuth Multi-Model Video & Image Generation MCP"},
                {"huggingface", "HuggingFace", "dev", "https://huggingface.co/mcp", "https://huggingface.co/settings/tokens", "Authorization", "Bearer ", "AI Models, Spaces, Wan2.1 Video & Datasets"},
                {"google_drive", "Google Drive", "productivity", "https://www.googleapis.com/drive/v3", "", "Authorization", "Bearer ", "Search, read & upload Drive files via Google OAuth"},
                {"google_search_console", "Search Console", "search", "https://www.googleapis.com/webmasters/v3", "", "Authorization", "Bearer ", "Indexing, sitemaps & SEO search analytics via Google OAuth"}
        };

        java.util.LinkedHashMap<String, JSONObject> map = new java.util.LinkedHashMap<>();
        for (String[] row : catalog) {
            try {
                JSONObject o = new JSONObject()
                        .put("id", row[0])
                        .put("name", row[1])
                        .put("category", row[2])
                        .put("transport", "jarvis_os".equals(row[0]) ? "companion_mcp" : "http")
                        .put("serverUrl", row[3])
                        .put("tokenHintUrl", row[4])
                        .put("headerName", row[5])
                        .put("headerPrefix", row[6])
                        .put("description", row[7])
                        .put("enabled", false)
                        .put("connected", false)
                        .put("tools", new JSONArray())
                        .put("standalone", true);
                map.put(row[0], o);
            } catch (Exception ignored) {}
        }

        // Overlay any locally connected/saved standalone MCPs
        JSONArray saved = prefs.getStandaloneMcpsArray();
        for (int i = 0; i < saved.length(); i++) {
            JSONObject s = saved.optJSONObject(i);
            if (s == null) continue;
            String id = s.optString("id", "");
            if (id.isEmpty()) continue;
            JSONObject existing = map.get(id);
            if (existing != null) {
                try {
                    java.util.Iterator<String> keys = s.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        existing.put(k, s.get(k));
                    }
                } catch (Exception ignored) {}
            } else {
                map.put(id, s);
            }
        }

        // Auto-reflect saved GitHub/Vercel tokens if configured in APK
        try {
            if (!prefs.getGithubToken().trim().isEmpty() && map.containsKey("github")) {
                map.get("github").put("hasAuthToken", true);
            }
            if (!prefs.getVercelToken().trim().isEmpty() && map.containsKey("vercel")) {
                map.get("vercel").put("hasAuthToken", true);
            }
        } catch (Exception ignored) {}

        JSONArray out = new JSONArray();
        for (JSONObject o : map.values()) out.put(o);
        return out;
    }

    private JSONObject findStandaloneMcpSpec(String id, JSONObject extraSpec) {
        JSONArray arr = buildStandaloneCatalogJsonArray();
        JSONObject found = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && id != null && id.equals(o.optString("id", ""))) {
                found = o;
                break;
            }
        }
        if (found == null) found = new JSONObject();
        if (extraSpec != null) {
            try {
                java.util.Iterator<String> keys = extraSpec.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    if (!found.has(k) || extraSpec.optString(k, "").length() > 0) {
                        found.put(k, extraSpec.get(k));
                    }
                }
            } catch (Exception ignored) {}
        }
        return found;
    }

    private JSONObject probeDirectHttpMcpConnect(JSONObject connSpec) {
        JSONObject res = new JSONObject();
        try {
            String id = connSpec.optString("id", "");
            String name = connSpec.optString("name", id);
            String url = connSpec.optString("serverUrl", "").trim();
            String tokenHintUrl = connSpec.optString("tokenHintUrl", "");
            String headerName = connSpec.optString("headerName", "Authorization");
            String headerPrefix = connSpec.optString("headerPrefix", "Bearer ");

            if (url.isEmpty()) {
                return res.put("success", false)
                        .put("mode", "termux_offline_helper")
                        .put("id", id)
                        .put("name", name)
                        .put("error", name + " (stdio CLI MCP) को चलाने के लिए Termux/AntiGem Server (:8080) चालू होना ज़रूरी है।");
            }

            java.util.Map<String, String> headers = new java.util.HashMap<>();
            headers.put("Accept", "application/json, text/event-stream");
            String token = connSpec.optString("bearerToken", "").trim();
            if (token.isEmpty() && "github".equals(id)) token = prefs.getGithubToken().trim();
            if (token.isEmpty() && "vercel".equals(id)) token = prefs.getVercelToken().trim();
            if (!token.isEmpty()) {
                headers.put(headerName, headerPrefix + token);
            }

            JSONObject initRpc = new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", 1)
                    .put("method", "initialize")
                    .put("params", new JSONObject()
                            .put("protocolVersion", "2024-11-05")
                            .put("capabilities", new JSONObject())
                            .put("clientInfo", new JSONObject().put("name", "jarvis-android-direct").put("version", "5.4.1")));

            HttpJson.Resp rInit = HttpJson.postJson(url, headers, initRpc.toString(), 9000);
            if (rInit.ok && rInit.body != null && !rInit.body.trim().isEmpty()) {
                // Attempt tools/list right away!
                JSONArray toolsArr = new JSONArray();
                try {
                    JSONObject listRpc = new JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list").put("params", new JSONObject());
                    HttpJson.Resp rList = HttpJson.postJson(url, headers, listRpc.toString(), 9000);
                    if (rList.ok && rList.body != null) {
                        String rawList = rList.body.trim();
                        if (rawList.contains("data:")) {
                            for (String ln : rawList.split("\n")) {
                                if (ln.trim().startsWith("data:")) {
                                    String d = ln.trim().substring(5).trim();
                                    if (d.startsWith("{")) {
                                        JSONObject j = new JSONObject(d);
                                        if (j.has("result") && j.getJSONObject("result").has("tools")) {
                                            toolsArr = j.getJSONObject("result").getJSONArray("tools");
                                            break;
                                        }
                                    }
                                }
                            }
                        } else if (rawList.startsWith("{")) {
                            JSONObject j = new JSONObject(rawList);
                            if (j.has("result") && j.getJSONObject("result").has("tools")) {
                                toolsArr = j.getJSONObject("result").getJSONArray("tools");
                            }
                        }
                    }
                } catch (Exception ignored) {}

                JSONObject saved = new JSONObject(connSpec.toString());
                saved.put("enabled", true);
                saved.put("connected", true);
                saved.put("lastStatus", "online");
                saved.put("tools", toolsArr);
                saved.put("standalone", true);
                saved.put("dirtySync", !token.isEmpty());
                if (!token.isEmpty()) saved.put("bearerToken", token).put("hasAuthToken", true);
                prefs.saveStandaloneMcp(saved);

                return res.put("success", true)
                        .put("mode", "direct_connected")
                        .put("id", id)
                        .put("name", name)
                        .put("toolCount", toolsArr.length())
                        .put("tools", toolsArr);
            }

            // Before requiring manual token paste, check if this HTTP MCP supports RFC 9728 + RFC 7591 OAuth + PKCE
            if (token.isEmpty() && url.startsWith("http")) {
                JSONObject oauthRes = tryStartDirectHttpMcpOAuth(connSpec, url, id, name);
                if (oauthRes != null) return oauthRes;
            }

            // Auth required / OAuth protected MCP -> offer instant Token Paste + In-App Sign-In + Termux Start Helper
            return res.put("success", true)
                    .put("mode", "token_required")
                    .put("id", id)
                    .put("name", name)
                    .put("authHintUrl", tokenHintUrl)
                    .put("headerName", headerName)
                    .put("coreOfflineNotice", true)
                    .put("message", name + " के लिए Token पेस्ट करें या Termux/AntiGem Server (:8080) चालू करें।");
        } catch (Exception e) {
            try { return res.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) { return res; }
        }
    }

    @JavascriptInterface
    public void loadMcpConnectors() {
        new Thread(() -> {
            String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
            String payload;
            if (!base.isEmpty()) {
                coreHttpOnlineCached = true;
                syncStandaloneMcpsToCore(base);
                HttpJson.Resp r = HttpJson.get(base + "/api/mcp/connectors", null, 7000);
                if (r.ok && r.body != null) {
                    payload = r.body;
                } else {
                    coreHttpOnlineCached = false;
                    payload = buildStandaloneOfflineConnectorsPayload();
                }
            } else {
                coreHttpOnlineCached = false;
                payload = buildStandaloneOfflineConnectorsPayload();
            }
            act.emitJs("window.onMcpConnectorsLoaded && window.onMcpConnectorsLoaded(" + payload + ");");
        }).start();
    }

    private String buildStandaloneOfflineConnectorsPayload() {
        try {
            return new JSONObject()
                    .put("success", true)
                    .put("offline", true)
                    .put("standalone", true)
                    .put("connectors", buildStandaloneCatalogJsonArray())
                    .toString();
        } catch (Exception e) {
            return "{\"success\":false,\"offline\":true,\"connectors\":[]}";
        }
    }

    @JavascriptInterface
    public void syncAntigemMcpConnectors() {
        toast("⬇ AntiGem + Open MCPs सिंक हो रहे हैं...");
        new Thread(() -> {
            String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, true);
            if (base.isEmpty()) {
                coreHttpOnlineCached = false;
                String offlinePayload = buildStandaloneOfflineConnectorsPayload();
                act.emitJs("window.onMcpConnectorsLoaded && window.onMcpConnectorsLoaded(" + offlinePayload + ");");
                act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult({success:false,mode:'termux_offline_helper',error:'Termux/AntiGem Server (:8080) बंद है'});");
                return;
            }
            coreHttpOnlineCached = true;
            HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/connectors/sync-antigem", null, "{}", 28000);
            if (r.ok && r.body != null) {
                act.emitJs("window.onMcpConnectorsLoaded && window.onMcpConnectorsLoaded(" + r.body + ");");
                toast("✅ AntiGem व Local MCPs लोड हो गए!");
            } else {
                toast("⚠️ Sync त्रुटि: " + (r.error != null ? r.error : "HTTP error"));
            }
        }).start();
    }

    @JavascriptInterface
    public void autoConnectAllMcps() {
        toast("⚡ सभी Local व Open MCP Tools लोड हो रहे हैं...");
        new Thread(() -> {
            String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, true);
            if (!base.isEmpty()) {
                coreHttpOnlineCached = true;
                HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/connectors/auto-connect-all", null, "{}", 35000);
                if (r.ok && r.body != null) {
                    act.emitJs("window.onMcpConnectorsLoaded && window.onMcpConnectorsLoaded(" + r.body + ");");
                    try {
                        JSONObject j = new JSONObject(r.body);
                        JSONObject auto = j.optJSONObject("auto");
                        int online = auto != null ? auto.optInt("onlineCount", 0) : 0;
                        int tools = auto != null ? auto.optInt("totalToolsLoaded", 0) : 0;
                        toast("✅ " + online + " MCP सर्वर ऑनलाइन (" + tools + " tools लोड)!");
                    } catch (Exception e) {
                        toast("✅ MCP Tools लोड हो गए!");
                    }
                    return;
                }
            }

            // Direct Android fallback for Open MCPs (Context7, Cloudflare Docs, saved tokens)
            coreHttpOnlineCached = false;
            int connCount = 0;
            int toolSum = 0;
            for (String cid : new String[]{"context7", "cloudflare_docs"}) {
                JSONObject res = probeDirectHttpMcpConnect(findStandaloneMcpSpec(cid, null));
                if ("direct_connected".equals(res.optString("mode", ""))) {
                    connCount++;
                    toolSum += res.optInt("toolCount", 0);
                }
            }
            act.emitJs("window.onMcpConnectorsLoaded && window.onMcpConnectorsLoaded(" + buildStandaloneOfflineConnectorsPayload() + ");");
            toast(connCount > 0
                    ? ("⚡ Android Direct Mode से " + connCount + " Open MCP (" + toolSum + " tools) कनेक्ट हो गए! Termux Server बंद है।")
                    : "⚠️ Termux Core (8080) बंद है — नीचे Built-in MCP पर टैप करके Direct Connect करें।");
        }).start();
    }

    @JavascriptInterface
    public void loadWorldMcpRegistry(String query, boolean live) {
        new Thread(() -> {
            try {
                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
                if (base.isEmpty()) base = prefs.getTermuxHttpUrl();
                String q = query == null ? "" : java.net.URLEncoder.encode(query.trim(), "UTF-8");
                String url = base + "/api/mcp/world-registry?q=" + q + "&limit=80" + (live ? "&live=1" : "");
                HttpJson.Resp r = HttpJson.get(url, null, 15000);
                String payload = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"offline\":true,\"items\":[]}";
                act.emitJs("window.onWorldMcpRegistryLoaded && window.onWorldMcpRegistryLoaded(" + payload + ");");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void syncWorldMcpRegistry() {
        toast("🌍 World MCP Registry डाउनलोड हो रही है...");
        new Thread(() -> {
            String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, true);
            if (base.isEmpty()) {
                act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult({success:false,mode:'termux_offline_helper',error:'World Registry सिंक के लिए Termux/AntiGem Core (8080) चालू करें।'});");
                return;
            }
            HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/world-registry/sync", null, "{\"maxPages\":12,\"resetCursor\":true}", 35000);
            if (r.ok && r.body != null) {
                act.emitJs("window.onWorldMcpRegistryLoaded && window.onWorldMcpRegistryLoaded(" + r.body + ");");
                try {
                    JSONObject j = new JSONObject(r.body);
                    toast("🌍 " + j.optInt("totalWorldCached", j.optInt("count", 0)) + " World MCP सर्वर लोड हो गए!");
                } catch (Exception e) {
                    toast("🌍 World MCP Registry सिंक हो गई!");
                }
            } else {
                toast("World Registry त्रुटि: " + (r.error != null ? r.error : "नेटकर्व/सर्वर एरर"));
            }
        }).start();
    }

    @JavascriptInterface
    public void installAndConnectWorldMcp(String itemJson) {
        toast("🌐 Browser Auth / MCP लिंक तैयार हो रहा है...");
        new Thread(() -> {
            try {
                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, true);
                if (base.isEmpty()) {
                    JSONObject spec = new JSONObject(itemJson == null || itemJson.trim().isEmpty() ? "{}" : itemJson);
                    JSONObject fb = probeDirectHttpMcpConnect(findStandaloneMcpSpec(spec.optString("id", ""), spec));
                    if ("direct_connected".equals(fb.optString("mode", ""))) {
                        toast("✅ " + fb.optString("name", "MCP") + " Direct Android से कनेक्ट हो गया (" + fb.optInt("toolCount", 0) + " tools)!");
                        loadMcpConnectors();
                        return;
                    }
                    act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + fb.toString() + ");");
                    return;
                }
                coreHttpOnlineCached = true;
                HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/world-registry/install-connect",
                        null, itemJson == null ? "{}" : itemJson, 30000);
                if (!r.ok || r.body == null) {
                    toast("⚠️ MCP Connect त्रुटि: " + (r.error != null ? r.error : ("HTTP " + r.code)));
                    return;
                }
                JSONObject j = new JSONObject(r.body);
                String mode = j.optString("mode", "");
                if ("browser_oauth".equals(mode) && !j.optString("authUrl", "").isEmpty()) {
                    openInAppAuth(j.getString("authUrl"), j.optString("name", "MCP Sign-In"));
                    toast("🔒 ऐप के अंदर ही Sign-In / Allow दबाएँ!");
                    act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + j.toString() + ");");
                    return;
                }
                if ("direct_connected".equals(mode)) {
                    toast("✅ " + j.optString("name", "MCP") + " कनेक्ट हो गया (" + j.optInt("toolCount", 0) + " tools)");
                    loadMcpConnectors();
                    return;
                }
                act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + j.toString() + ");");
                loadMcpConnectors();
            } catch (Exception e) {
                toast("World MCP Connect error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void installGithubPluginRepo(String repoUrl) {
        toast("🐙 GitHub Plugin / Skills Repo लोड हो रहा है...");
        new Thread(() -> {
            try {
                String body = new JSONObject().put("repoUrl", repoUrl == null ? "" : repoUrl.trim()).toString();
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/plugins/install-github", null, body, 60000);
                if (r.ok && r.body != null) {
                    JSONObject j = new JSONObject(r.body);
                    JSONObject pluginsObj = j.optJSONObject("plugins");
                    if (pluginsObj != null) {
                        act.emitJs("window.onAllPluginsLoaded && window.onAllPluginsLoaded(" + pluginsObj.toString() + ");");
                    } else {
                        loadAllPlugins();
                    }
                    toast(j.optBoolean("success", false)
                            ? ("✅ GitHub Repo इंस्टॉल हुआ (" + j.optString("repoDir", "") + ")")
                            : ("❌ " + j.optString("error", "Install failed")));
                } else {
                    toast("Termux core (8080) बंद है");
                }
            } catch (Exception e) {
                toast("GitHub Plugin error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void searchGithubMcpRepos(String query, String kind) {
        new Thread(() -> {
            try {
                String q = query == null ? "" : java.net.URLEncoder.encode(query.trim(), "UTF-8");
                String k = kind == null ? "all" : java.net.URLEncoder.encode(kind.trim(), "UTF-8");
                HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/plugins/search-github?q=" + q + "&kind=" + k + "&limit=20", null, 15000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"repositories\":[]}";
                act.emitJs("window.onGithubMcpReposLoaded && window.onGithubMcpReposLoaded(" + out + ");");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void inspectGithubRepoInApp(String repoSlug) {
        toast("👁️ GitHub Repo (In-App) लोड हो रहा है...");
        new Thread(() -> {
            try {
                String q = repoSlug == null ? "" : java.net.URLEncoder.encode(repoSlug.trim(), "UTF-8");
                HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/plugins/inspect-github?repo=" + q, null, 15000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"error\":\"Repo inspect failed\"}";
                act.emitJs("window.onGithubRepoInspected && window.onGithubRepoInspected(" + out + ");");
            } catch (Exception e) {
                toast("Inspect error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void saveMcpConnector(String json) {
        new Thread(() -> {
            try {
                JSONObject incoming = new JSONObject(json == null || json.trim().isEmpty() ? "{}" : json);
                String id = incoming.optString("id", "").trim();
                if (id.isEmpty()) id = incoming.optString("name", "mcp_" + System.currentTimeMillis()).toLowerCase(Locale.US).replaceAll("[^a-z0-9_.-]+", "_");
                incoming.put("id", id);
                JSONObject merged = findStandaloneMcpSpec(id, incoming);
                merged.put("dirtySync", true);
                prefs.saveStandaloneMcp(merged);

                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
                if (!base.isEmpty()) {
                    coreHttpOnlineCached = true;
                    HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/connectors", null, merged.toString(), 9000);
                    if (r.ok && r.body != null) {
                        merged.put("dirtySync", false);
                        prefs.saveStandaloneMcp(merged);
                        act.emitJs("window.onMcpConnectorsLoaded && window.onMcpConnectorsLoaded(" + r.body + ");");
                        toast("✅ MCP Connector अपडेट हो गया!");
                        return;
                    }
                }
                // Offline direct Android test & persist!
                JSONObject direct = probeDirectHttpMcpConnect(merged);
                loadMcpConnectors();
                toast("direct_connected".equals(direct.optString("mode", ""))
                        ? ("✅ " + merged.optString("name", id) + " Direct Android से कनेक्ट हो गया (" + direct.optInt("toolCount", 0) + " tools)!")
                        : ("✅ " + merged.optString("name", id) + " लोकल में सेव हो गया — Core आते ही ऑटो-सिंक होगा!"));
            } catch (Exception e) {
                toast("MCP सेव एरर: " + e.getMessage());
            }
        }).start();
    }

    private JSONObject tryStartDirectHttpMcpOAuth(JSONObject connSpec, String mcpUrl, String id, String name) {
        try {
            Uri parsed = Uri.parse(mcpUrl);
            String scheme = parsed.getScheme() == null ? "https" : parsed.getScheme();
            String host = parsed.getHost();
            if (host == null || host.isEmpty()) return null;
            int portNum = parsed.getPort();
            String origin = scheme + "://" + host + (portNum > 0 ? (":" + portNum) : "");
            String path = parsed.getPath() == null ? "" : parsed.getPath();

            JSONObject prm = null;
            String[] prmUrls = path.isEmpty() || "/".equals(path)
                    ? new String[]{origin + "/.well-known/oauth-protected-resource"}
                    : new String[]{origin + "/.well-known/oauth-protected-resource" + path, origin + "/.well-known/oauth-protected-resource"};
            for (String pu : prmUrls) {
                HttpJson.Resp r = HttpJson.get(pu, null, 7000);
                if (r.ok && r.body != null && r.body.trim().startsWith("{")) {
                    prm = new JSONObject(r.body);
                    break;
                }
            }

            String asBase = origin;
            if (prm != null && prm.has("authorization_servers")) {
                JSONArray asArr = prm.optJSONArray("authorization_servers");
                if (asArr != null && asArr.length() > 0) {
                    String candidate = asArr.optString(0, "").trim();
                    if (!candidate.isEmpty()) asBase = candidate;
                }
            }
            asBase = asBase.replaceAll("/+$", "");

            JSONObject meta = null;
            for (String mu : new String[]{asBase + "/.well-known/oauth-authorization-server", asBase + "/.well-known/openid-configuration"}) {
                HttpJson.Resp r = HttpJson.get(mu, null, 7000);
                if (r.ok && r.body != null && r.body.trim().startsWith("{")) {
                    meta = new JSONObject(r.body);
                    break;
                }
            }
            if (meta == null) return null;

            String authEp = meta.optString("authorization_endpoint", "").trim();
            String tokEp = meta.optString("token_endpoint", "").trim();
            String regEp = meta.optString("registration_endpoint", "").trim();
            if (authEp.isEmpty() || tokEp.isEmpty() || regEp.isEmpty()) return null;

            byte[] rand = new byte[32];
            new SecureRandom().nextBytes(rand);
            String verifier = Base64.encodeToString(rand, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            byte[] dig = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            String challenge = Base64.encodeToString(dig, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            byte[] stBytes = new byte[12];
            new SecureRandom().nextBytes(stBytes);
            String state = Base64.encodeToString(stBytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);

            final java.net.ServerSocket ss = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
            ss.setSoTimeout(180000);
            int cbPort = ss.getLocalPort();
            final String redirectUri = "http://127.0.0.1:" + cbPort + "/oauth/mcp-callback";

            JSONObject regBody = new JSONObject()
                    .put("client_name", "JARVIS AI Android")
                    .put("redirect_uris", new JSONArray().put(redirectUri))
                    .put("grant_types", new JSONArray().put("authorization_code").put("refresh_token"))
                    .put("response_types", new JSONArray().put("code"))
                    .put("token_endpoint_auth_method", "none");
            HttpJson.Resp rr = HttpJson.postJson(regEp, null, regBody.toString(), 9000);
            if (!rr.ok || rr.body == null || !rr.body.trim().startsWith("{")) {
                try { ss.close(); } catch (Exception ignored) {}
                return null;
            }
            JSONObject regJson = new JSONObject(rr.body);
            final String clientId = regJson.optString("client_id", "").trim();
            final String clientSecret = regJson.optString("client_secret", "").trim();
            if (clientId.isEmpty()) {
                try { ss.close(); } catch (Exception ignored) {}
                return null;
            }

            StringBuilder authSb = new StringBuilder(authEp);
            authSb.append(authEp.contains("?") ? "&" : "?")
                    .append("response_type=code")
                    .append("&client_id=").append(URLEncoder.encode(clientId, "UTF-8"))
                    .append("&redirect_uri=").append(URLEncoder.encode(redirectUri, "UTF-8"))
                    .append("&state=").append(URLEncoder.encode(state, "UTF-8"))
                    .append("&code_challenge=").append(URLEncoder.encode(challenge, "UTF-8"))
                    .append("&code_challenge_method=S256");
            String prmRes = prm != null ? prm.optString("resource", "").trim() : "";
            if (!prmRes.isEmpty()) {
                authSb.append("&resource=").append(URLEncoder.encode(prmRes, "UTF-8"));
            }

            final String expectedState = state;
            final String tokenEndpoint = tokEp;
            final String verifierFinal = verifier;
            final JSONObject specCopy = new JSONObject(connSpec.toString());
            new Thread(() -> {
                try (java.net.ServerSocket server = ss;
                     java.net.Socket sock = server.accept()) {
                    sock.setSoTimeout(8000);
                    java.io.BufferedReader br = new java.io.BufferedReader(
                            new java.io.InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
                    String reqLine = br.readLine();
                    while (true) {
                        String hdrLn = br.readLine();
                        if (hdrLn == null || hdrLn.isEmpty()) break;
                    }
                    String code = "";
                    String gotState = "";
                    String oauthErr = "";
                    if (reqLine != null) {
                        String[] parts = reqLine.split("\\s+");
                        if (parts.length >= 2) {
                            Uri cbUri = Uri.parse("http://127.0.0.1" + parts[1]);
                            String qCode = cbUri.getQueryParameter("code");
                            String qSt = cbUri.getQueryParameter("state");
                            String qEr = cbUri.getQueryParameter("error");
                            if (qCode != null) code = qCode;
                            if (qSt != null) gotState = qSt;
                            if (qEr != null) oauthErr = qEr;
                        }
                    }

                    boolean okFlow = !code.isEmpty() && expectedState.equals(gotState);
                    if (okFlow) {
                        java.util.Map<String, String> form = new java.util.HashMap<>();
                        form.put("grant_type", "authorization_code");
                        form.put("code", code);
                        form.put("redirect_uri", redirectUri);
                        form.put("client_id", clientId);
                        form.put("code_verifier", verifierFinal);
                        if (!clientSecret.isEmpty()) form.put("client_secret", clientSecret);
                        HttpJson.Resp tr = HttpJson.postForm(tokenEndpoint, null, form, 12000);
                        String accessToken = "";
                        if (tr.ok && tr.body != null && tr.body.trim().startsWith("{")) {
                            accessToken = new JSONObject(tr.body).optString("access_token", "").trim();
                        }
                        if (!accessToken.isEmpty()) {
                            specCopy.put("bearerToken", accessToken);
                            specCopy.put("hasAuthToken", true);
                            specCopy.put("enabled", true);
                            specCopy.put("connected", true);
                            specCopy.put("standalone", true);
                            specCopy.put("dirtySync", true);
                            prefs.saveStandaloneMcp(specCopy);
                            probeDirectHttpMcpConnect(specCopy);
                            toast("✅ " + name + " MCP 1-Click OAuth से कनेक्ट हो गया!");
                            loadMcpConnectors();
                        } else {
                            okFlow = false;
                            oauthErr = "Token exchange failed";
                        }
                    }

                    String htmlOut = "<!doctype html><html><body style='background:#070B18;color:#F8FAFC;font-family:sans-serif;text-align:center;padding:40px'>"
                            + (okFlow ? "<h2>✅ " + android.text.TextUtils.htmlEncode(name) + " Connected!</h2><p>You can close this window and return to JARVIS AI.</p>"
                                      : "<h2>⚠️ Connection Issue</h2><p>" + android.text.TextUtils.htmlEncode(oauthErr.isEmpty() ? "Authorization cancelled" : oauthErr) + "</p>")
                            + "</body></html>";
                    byte[] bodyBytes = htmlOut.getBytes(StandardCharsets.UTF_8);
                    java.io.OutputStream os = sock.getOutputStream();
                    os.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + bodyBytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    os.write(bodyBytes);
                    os.flush();
                } catch (Exception ignored) {
                    try { ss.close(); } catch (Exception ignored2) {}
                }
            }, "McpOAuthLoopback-" + id).start();

            return new JSONObject()
                    .put("success", true)
                    .put("mode", "browser_oauth")
                    .put("id", id)
                    .put("name", name)
                    .put("authUrl", authSb.toString());
        } catch (Exception ignored) {
            return null;
        }
    }

    @JavascriptInterface
    public void connectGoogleBasic() {
        toast("🌐 Google Sign-In खुल रहा है...");
        if (!OAuthManager.launchGoogleBasicOAuth(act, prefs)) {
            toast("ब्राउज़र खोलने में समस्या आई — Google Client ID जांचें");
        }
    }

    @JavascriptInterface
    public void connectGoogleWorkspace() {
        toast("🌐 Google Drive & Search Console Sign-In खुल रहा है...");
        if (!OAuthManager.launchGoogleWorkspaceOAuth(act, prefs)) {
            toast("ब्राउज़र खोलने में समस्या आई — YouTube/Google Client ID जांचें");
        }
    }

    @JavascriptInterface
    public void disconnectGoogleWorkspace() {
        prefs.clearGoogleWorkspaceAuth();
        new Thread(() -> {
            HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/integrations/google/disconnect", null, "{}", 4000);
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
        }).start();
        toast("Google Workspace डिस्कनेक्ट किया गया");
    }

    private JSONObject probeCompanionJarvisOsMcp() {
        JSONObject out = new JSONObject();
        try {
            android.content.pm.PackageManager pm = act.getPackageManager();
            boolean installed = false;
            try {
                pm.getPackageInfo("com.israil.jarvisos", 0);
                installed = true;
            } catch (Exception ignored) {}
            if (!installed) {
                return out.put("success", false).put("mode", "companion_missing").put("id", "jarvis_os")
                        .put("name", "JarvisOS IDE & MCPs")
                        .put("error", "JarvisOS APK (com.israil.jarvisos) install nahi hai — pehle JarvisOS install karein.");
            }
            if (pm.resolveContentProvider("com.israil.jarvisos.mcp.provider", 0) == null) {
                return out.put("success", false).put("mode", "companion_update").put("id", "jarvis_os")
                        .put("name", "JarvisOS IDE & MCPs")
                        .put("error", "JarvisOS v8.4.3+ update install karein taaki mutual MCP provider active ho.");
            }
            if (pm.checkSignatures(act.getPackageName(), "com.israil.jarvisos") != android.content.pm.PackageManager.SIGNATURE_MATCH) {
                return out.put("success", false).put("mode", "signature_mismatch").put("id", "jarvis_os")
                        .put("error", "APK signing certificate mismatch between JARVIS AI and JarvisOS.");
            }
            Uri uri = Uri.parse("content://com.israil.jarvisos.mcp.provider");
            JSONObject initRpc = new JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "initialize")
                    .put("params", new JSONObject().put("protocolVersion", "2024-11-05")
                            .put("clientInfo", new JSONObject().put("name", "jarvis-ai").put("version", JarvisAuthContentProvider.SERVER_VERSION)));
            act.getContentResolver().call(uri, "mcp_rpc", initRpc.toString(), null);
            JSONObject listRpc = new JSONObject().put("jsonrpc", "2.0").put("id", 2).put("method", "tools/list").put("params", new JSONObject());
            android.os.Bundle listB = act.getContentResolver().call(uri, "mcp_rpc", listRpc.toString(), null);
            JSONArray toolsArr = new JSONArray();
            if (listB != null) {
                String js = listB.getString("json", "{}");
                if (js.trim().startsWith("{")) {
                    JSONObject parsed = new JSONObject(js);
                    if (parsed.has("result") && parsed.getJSONObject("result").has("tools")) {
                        toolsArr = parsed.getJSONObject("result").getJSONArray("tools");
                    }
                }
            }
            JSONObject handPayload = new JSONObject()
                    .put("companion_pkg", act.getPackageName())
                    .put("tools", JarvisAuthContentProvider.buildMcpToolsList());
            act.getContentResolver().call(uri, "mcp_handshake", handPayload.toString(), null);

            JSONObject saved = findStandaloneMcpSpec("jarvis_os", new JSONObject()
                    .put("id", "jarvis_os")
                    .put("enabled", true)
                    .put("connected", true)
                    .put("hasAuthToken", true)
                    .put("lastStatus", "online")
                    .put("tools", toolsArr)
                    .put("standalone", true));
            prefs.saveStandaloneMcp(saved);
            return out.put("success", true)
                    .put("mode", "direct_connected")
                    .put("id", "jarvis_os")
                    .put("name", "JarvisOS IDE & 26,888+ MCPs")
                    .put("toolCount", toolsArr.length())
                    .put("tools", toolsArr)
                    .put("message", "✅ JarvisOS aur JARVIS AI mutually MCP ki tarah connect ho gaye (" + toolsArr.length() + " tools)!");
        } catch (Exception e) {
            try { return out.put("success", false).put("error", String.valueOf(e.getMessage())); }
            catch (Exception ignored) { return out; }
        }
    }

    @JavascriptInterface
    public void connectJarvisOsMcp() {
        toast("🔗 Connecting JarvisOS as MCP...");
        new Thread(() -> {
            JSONObject res = probeCompanionJarvisOsMcp();
            boolean ok = res.optBoolean("success", false);
            toast(ok ? res.optString("message", "✅ JarvisOS MCP Connected!") : res.optString("error", "Connect failed"));
            act.emitJs("window.onJarvisOsMcpStatus && window.onJarvisOsMcpStatus(" + res.toString() + ");");
            if (ok) {
                act.emitJs("window.onMcpOAuthCompleted && window.onMcpOAuthCompleted({id:'jarvis_os',name:'JarvisOS MCP'});");
                loadMcpConnectors();
            } else {
                act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + res.toString() + ");");
            }
            act.emitJs("window.refreshState && window.refreshState();");
        }).start();
    }

    @JavascriptInterface
    public void connectAppStoreMcp(String id) {
        if ("jarvis_os".equals(id)) {
            connectJarvisOsMcp();
            return;
        }
        toast("🔗 " + id + " से कनेक्ट हो रहा है...");
        new Thread(() -> {
            try {
                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, true);
                if (!base.isEmpty()) {
                    coreHttpOnlineCached = true;
                    String body = new JSONObject().put("id", id == null ? "" : id).toString();
                    HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/connectors/oauth/start", null, body, 30000);
                    if (r.ok && r.body != null) {
                        JSONObject j = new JSONObject(r.body);
                        String mode = j.optString("mode", "");
                        if ("browser_oauth".equals(mode) && !j.optString("authUrl", "").isEmpty()) {
                            openInAppAuth(j.getString("authUrl"), j.optString("name", id));
                            toast("🔒 ऐप के अंदर ही लॉगिन / Allow दबाएँ!");
                            act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + j.toString() + ");");
                            return;
                        }
                        if ("direct_connected".equals(mode)) {
                            toast("✅ " + j.optString("name", id) + " कनेक्ट हो गया (" + j.optInt("toolCount", 0) + " tools)");
                            loadMcpConnectors();
                            return;
                        }
                        act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + j.toString() + ");");
                        return;
                    }
                    // If server WAS online and returned HTTP error (not connection refused), report real error OR try direct fallback
                    if (r.code >= 400) {
                        JSONObject fb = probeDirectHttpMcpConnect(findStandaloneMcpSpec(id, null));
                        if ("browser_oauth".equals(fb.optString("mode", "")) && !fb.optString("authUrl", "").isEmpty()) {
                            openInAppAuth(fb.getString("authUrl"), fb.optString("name", id));
                            toast("🔒 ऐप के अंदर ही लॉगिन / Allow दबाएँ!");
                        }
                        act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + fb.toString() + ");");
                        return;
                    }
                }

                // Server genuinely offline (:8080 not reachable) -> run Direct Android Standalone Fallback!
                coreHttpOnlineCached = false;
                JSONObject fb = probeDirectHttpMcpConnect(findStandaloneMcpSpec(id, null));
                if ("direct_connected".equals(fb.optString("mode", ""))) {
                    toast("✅ " + fb.optString("name", id) + " Direct Android से कनेक्ट हो गया (" + fb.optInt("toolCount", 0) + " tools)!");
                    loadMcpConnectors();
                    return;
                }
                if ("browser_oauth".equals(fb.optString("mode", "")) && !fb.optString("authUrl", "").isEmpty()) {
                    openInAppAuth(fb.getString("authUrl"), fb.optString("name", id));
                    toast("🔒 Direct Android OAuth खोल दिया गया है — लॉगिन / Allow दबाएँ!");
                }
                act.emitJs("window.onMcpConnectFlowResult && window.onMcpConnectFlowResult(" + fb.toString() + ");");
            } catch (Exception e) {
                toast("Connect error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void disconnectAppStoreMcp(String id) {
        new Thread(() -> {
            try {
                prefs.removeStandaloneMcp(id);
                if ("jarvis_os".equals(id)) {
                    try {
                        act.getContentResolver().call(Uri.parse("content://com.israil.jarvisos.mcp.provider"), "mcp_disconnect", "jarvis_ai", null);
                    } catch (Exception ignored) {}
                    act.emitJs("window.onJarvisOsMcpStatus && window.onJarvisOsMcpStatus({success:true,connected:false});window.refreshState && window.refreshState();");
                }
                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
                if (!base.isEmpty()) {
                    String body = new JSONObject().put("id", id == null ? "" : id).toString();
                    HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/connectors/disconnect", null, body, 6000);
                    if (r.ok && r.body != null) {
                        act.emitJs("window.onMcpConnectorsLoaded && window.onMcpConnectorsLoaded(" + r.body + ");");
                        toast("⏻ " + id + " डिस्कनेक्ट हो गया");
                        return;
                    }
                }
                loadMcpConnectors();
                toast("⏻ " + id + " डिस्कनेक्ट हो गया");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void testMcpConnector(String id) {
        if ("jarvis_os".equals(id)) {
            connectJarvisOsMcp();
            return;
        }
        toast("🔌 MCP कनेक्शन टेस्ट हो रहा है: " + id);
        new Thread(() -> {
            try {
                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
                if (!base.isEmpty()) {
                    String body = new JSONObject().put("id", id).toString();
                    HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/connectors/test", null, body, 18000);
                    if (r.ok && r.body != null) {
                        act.emitJs("window.onMcpConnectorTested && window.onMcpConnectorTested(" + r.body + ");");
                        return;
                    }
                }
                JSONObject fb = probeDirectHttpMcpConnect(findStandaloneMcpSpec(id, null));
                boolean ok = "direct_connected".equals(fb.optString("mode", ""));
                JSONObject out = new JSONObject()
                        .put("success", ok)
                        .put("id", id)
                        .put("toolCount", fb.optInt("toolCount", 0))
                        .put("error", ok ? "" : fb.optString("message", fb.optString("error", "Auth needed or server offline")));
                act.emitJs("window.onMcpConnectorTested && window.onMcpConnectorTested(" + out + ");");
            } catch (Exception e) {
                toast("MCP Test error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void callMcpConnectorTool(String id, String toolName, String argsJson) {
        new Thread(() -> {
            try {
                JSONObject argsObj = (argsJson == null || argsJson.trim().isEmpty()) ? new JSONObject() : new JSONObject(argsJson);
                if ("jarvis_os".equals(id)) {
                    JSONObject cr = JarvisForegroundService.callCompanionJarvisOsMcp(act, "tools/call", toolName, argsObj);
                    act.emitJs("window.onMcpToolCallResult && window.onMcpToolCallResult(" + cr.toString() + ");");
                    return;
                }
                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
                if (!base.isEmpty()) {
                    String body = new JSONObject().put("id", id).put("toolName", toolName).put("args", argsObj).toString();
                    HttpJson.Resp r = HttpJson.postJson(base + "/api/mcp/connectors/call", null, body, 25000);
                    String out = (r.ok && r.body != null) ? r.body : new JSONObject().put("success", false).put("error", r.error).toString();
                    act.emitJs("window.onMcpToolCallResult && window.onMcpToolCallResult(" + out + ");");
                    return;
                }
                // Direct Android HTTP MCP tool execution fallback when 8080 is offline!
                JSONObject spec = findStandaloneMcpSpec(id, null);
                String url = spec.optString("serverUrl", "").trim();
                if (url.isEmpty()) {
                    act.emitJs("window.onMcpToolCallResult && window.onMcpToolCallResult({success:false,error:'Termux Core (8080) बंद है'});");
                    return;
                }
                java.util.Map<String, String> headers = new java.util.HashMap<>();
                headers.put("Accept", "application/json, text/event-stream");
                String token = spec.optString("bearerToken", "").trim();
                if (token.isEmpty() && "github".equals(id)) token = prefs.getGithubToken().trim();
                if (token.isEmpty() && "vercel".equals(id)) token = prefs.getVercelToken().trim();
                if (!token.isEmpty()) {
                    headers.put(spec.optString("headerName", "Authorization"), spec.optString("headerPrefix", "Bearer ") + token);
                }
                JSONObject callRpc = new JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("id", 3)
                        .put("method", "tools/call")
                        .put("params", new JSONObject().put("name", toolName).put("arguments", argsObj));
                HttpJson.Resp cr = HttpJson.postJson(url, headers, callRpc.toString(), 22000);
                String out = (cr.ok && cr.body != null)
                        ? new JSONObject().put("success", true).put("id", id).put("toolName", toolName).put("raw", cr.body).toString()
                        : new JSONObject().put("success", false).put("error", cr.error != null ? cr.error : "HTTP " + cr.code).toString();
                act.emitJs("window.onMcpToolCallResult && window.onMcpToolCallResult(" + out + ");");
            } catch (Exception e) {
                toast("MCP Call error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void readMcpConnectorResource(String id, String uri) {
        new Thread(() -> {
            try {
                String body = new JSONObject().put("id", id).put("uri", uri).toString();
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/mcp/connectors/resource", null, body, 25000);
                String out = (r.ok && r.body != null) ? r.body : new JSONObject().put("success", false).put("error", r.error).toString();
                act.emitJs("window.onMcpToolCallResult && window.onMcpToolCallResult(" + out + ");");
            } catch (Exception e) {
                toast("MCP Resource error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void getMcpConnectorPrompt(String id, String promptName, String argsJson) {
        new Thread(() -> {
            try {
                JSONObject argsObj = (argsJson == null || argsJson.trim().isEmpty()) ? new JSONObject() : new JSONObject(argsJson);
                String body = new JSONObject().put("id", id).put("promptName", promptName).put("args", argsObj).toString();
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/mcp/connectors/prompt", null, body, 25000);
                String out = (r.ok && r.body != null) ? r.body : new JSONObject().put("success", false).put("error", r.error).toString();
                act.emitJs("window.onMcpToolCallResult && window.onMcpToolCallResult(" + out + ");");
            } catch (Exception e) {
                toast("MCP Prompt error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void inspectMcpCapabilities(String id) {
        new Thread(() -> {
            try {
                if ("jarvis_os".equals(id)) {
                    JSONObject pr = probeCompanionJarvisOsMcp();
                    JSONObject outObj = new JSONObject()
                            .put("success", pr.optBoolean("success", false))
                            .put("id", "jarvis_os")
                            .put("connector", findStandaloneMcpSpec("jarvis_os", null))
                            .put("tools", pr.optJSONArray("tools") != null ? pr.optJSONArray("tools") : new JSONArray())
                            .put("error", pr.optString("error", ""));
                    act.emitJs("window.onMcpCapabilitiesLoaded && window.onMcpCapabilitiesLoaded(" + outObj.toString() + ");");
                    return;
                }
                String base = JarvisForegroundService.resolveActiveCoreUrlOrWake(act, false);
                if (!base.isEmpty()) {
                    String q = (id == null || id.trim().isEmpty()) ? "" : ("?id=" + java.net.URLEncoder.encode(id.trim(), "UTF-8"));
                    HttpJson.Resp r = HttpJson.get(base + "/api/mcp/connectors/capabilities" + q, null, 8000);
                    if (r.ok && r.body != null && r.body.trim().startsWith("{")) {
                        act.emitJs("window.onMcpCapabilitiesLoaded && window.onMcpCapabilitiesLoaded(" + r.body + ");");
                        return;
                    }
                }
                // Standalone Android fallback when Termux Core (:8080) is offline
                JSONObject spec = findStandaloneMcpSpec(id, null);
                JSONObject pr = probeDirectHttpMcpConnect(spec);
                JSONArray toolsArr = pr.optJSONArray("tools");
                if (toolsArr == null || toolsArr.length() == 0) toolsArr = spec.optJSONArray("tools");
                if (toolsArr == null) toolsArr = new JSONArray();
                JSONObject fbOut = new JSONObject()
                        .put("success", spec.optBoolean("connected", false) || "direct_connected".equals(pr.optString("mode", "")) || toolsArr.length() > 0)
                        .put("id", id)
                        .put("connector", spec)
                        .put("tools", toolsArr)
                        .put("error", pr.optString("error", ""));
                act.emitJs("window.onMcpCapabilitiesLoaded && window.onMcpCapabilitiesLoaded(" + fbOut.toString() + ");");
            } catch (Exception e) {
                toast("MCP Capabilities error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void loadAllPlugins() {
        new Thread(() -> {
            HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/plugins", null, 5000);
            if (r.ok && r.body != null) {
                act.emitJs("window.onAllPluginsLoaded && window.onAllPluginsLoaded(" + r.body + ");");
                return;
            }
            try {
                JSONObject offline = new JSONObject()
                    .put("success", true)
                    .put("offline", true)
                    .put("ecosystemPlugins", new JSONArray())
                    .put("builtinPlugins", new JSONArray());
                act.emitJs("window.onAllPluginsLoaded && window.onAllPluginsLoaded(" + offline.toString() + ");");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void togglePluginSetting(String id, String category, boolean enabled, String configJson) {
        new Thread(() -> {
            try {
                JSONObject req = new JSONObject()
                    .put("id", id)
                    .put("category", category == null ? "ecosystem" : category)
                    .put("enabled", enabled);
                if (configJson != null && !configJson.trim().isEmpty()) {
                    req.put("config", new JSONObject(configJson));
                }
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/plugins/toggle", null, req.toString(), 6000);
                if (r.ok && r.body != null) {
                    act.emitJs("window.onAllPluginsLoaded && window.onAllPluginsLoaded(" + r.body + ");");
                    toast((enabled ? "✅ Enabled: " : "⏻ Disabled: ") + id);
                } else {
                    toast("Plugin अपडेट के लिए Termux Core (8080) चालू रखें");
                }
            } catch (Exception e) {
                toast("Plugin error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void previewVideoProviderMedia(String providerId, String query) {
        toast("🔍 " + providerId + " मीडिया खोजा जा रहा है...");
        new Thread(() -> {
            try {
                JSONArray items = new JSONArray();
                String q = (query == null || query.trim().isEmpty()) ? "futuristic space neon tech" : query.trim();
                String ori = prefs.getAspect() == 0 ? "portrait" : "landscape";
                if ("pexels_stock".equals(providerId)) {
                    if (prefs.getPexelsKey().isEmpty()) {
                        act.emitJs("window.onVideoMediaPreview && window.onVideoMediaPreview({success:false,error:'पहले Setup → Plugins/Video में Pexels API Key डालें'});");
                        return;
                    }
                    items = VideoProviderEngine.searchPexels(prefs.getPexelsKey(), q, ori, 4);
                } else if ("pixabay_stock".equals(providerId)) {
                    if (prefs.getPixabayKey().isEmpty()) {
                        act.emitJs("window.onVideoMediaPreview && window.onVideoMediaPreview({success:false,error:'पहले Setup → Plugins/Video में Pixabay API Key डालें'});");
                        return;
                    }
                    items = VideoProviderEngine.searchPixabay(prefs.getPixabayKey(), q, 4);
                } else if ("klipy_gif".equals(providerId) || "giphy_gif".equals(providerId) || "wikimedia_gif".equals(providerId) || "documentary_free".equals(providerId)) {
                    items = VideoProviderEngine.searchMediaPreviewJson(prefs, providerId, q, ori, 4);
                } else {
                    items = VideoProviderEngine.searchMediaPreviewJson(providerId, q, ori, 4);
                }
                JSONObject out = new JSONObject().put("success", items.length() > 0).put("provider", providerId).put("items", items);
                act.emitJs("window.onVideoMediaPreview && window.onVideoMediaPreview(" + out.toString() + ");");
            } catch (Exception e) {
                toast("Media search error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void fetchJarvisBriefing(String city) {
        toast("🎩 J.A.R.V.I.S. लाइव ब्रीफ़िंग तैयार हो रही है...");
        new Thread(() -> {
            try {
                String q = city == null ? "" : java.net.URLEncoder.encode(city.trim(), "UTF-8");
                HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/briefing?location=" + q, null, 15000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"error\":\"Termux core offline\"}";
                act.emitJs("window.onJarvisBriefingLoaded && window.onJarvisBriefingLoaded(" + out + ");");
            } catch (Exception e) {
                toast("Briefing error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void loadOpenDoorState() {
        new Thread(() -> {
            HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/open-door/status", null, 6000);
            String out = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"offline\":true}";
            act.emitJs("window.onOpenDoorStateLoaded && window.onOpenDoorStateLoaded(" + out + ");");
        }).start();
    }

    @JavascriptInterface
    public void adoptGithubRepoOpenDoor(String repoUrl) {
        toast("🐙 GitHub Repo एडॉप्ट हो रहा है...");
        new Thread(() -> {
            try {
                String body = new JSONObject().put("repoUrl", repoUrl == null ? "" : repoUrl.trim()).toString();
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/open-door/adopt-github", null, body, 60000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"error\":\"Termux core offline or clone timeout\"}";
                act.emitJs("window.onGithubRepoAdopted && window.onGithubRepoAdopted(" + out + ");");
                loadOpenDoorState();
                loadMcpConnectors();
                loadAllPlugins();
            } catch (Exception e) {
                toast("Adopt error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void manageBackgroundJob(String action, String idOrCmd) {
        new Thread(() -> {
            try {
                JSONObject req = new JSONObject().put("action", action == null ? "bg_list" : action);
                if ("bg_start".equals(action)) req.put("command", idOrCmd == null ? "" : idOrCmd);
                else req.put("jobId", idOrCmd == null ? "" : idOrCmd);
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/open-door/background", null, req.toString(), 8000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false}";
                act.emitJs("window.onOpenDoorBgLoaded && window.onOpenDoorBgLoaded(" + out + ");");
                loadOpenDoorState();
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void saveJarvisMemory(String category, String key, String value) {
        new Thread(() -> {
            try {
                String body = new JSONObject()
                        .put("category", category == null ? "facts" : category)
                        .put("key", key == null ? "" : key)
                        .put("value", value == null ? "" : value)
                        .toString();
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/open-door/memory", null, body, 6000);
                if (r.ok && r.body != null) {
                    act.emitJs("window.onOpenDoorMemoryLoaded && window.onOpenDoorMemoryLoaded(" + r.body + ");");
                    loadOpenDoorState();
                    toast("🧠 Jarvis Memory में सेव हो गया!");
                }
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void openMiniBrowser(String urlOrQuery) {
        try {
            Intent i = new Intent(act, MiniBrowserActivity.class);
            if (urlOrQuery != null && !urlOrQuery.trim().isEmpty()) {
                i.putExtra(MiniBrowserActivity.EXTRA_URL, urlOrQuery.trim());
            }
            act.startActivity(i);
        } catch (Exception e) {
            toast("Mini Browser error: " + e.getMessage());
        }
    }

    @JavascriptInterface
    public void listLongMissions() {
        new Thread(() -> {
            HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/missions", null, 6000);
            String out = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"offline\":true,\"missions\":[]}";
            act.emitJs("window.onLongMissionsList && window.onLongMissionsList(" + out + ");");
        }).start();
    }

    @JavascriptInterface
    public void startLongMission(String goal, String cwd, int maxRounds, boolean autoRebuildApk) {
        if (goal == null || goal.trim().isEmpty()) {
            toast("कृपया बड़ा लक्ष्य / काम लिखें");
            return;
        }
        toast("🧠 Long Autonomous Mission (Jarvis ↔ AGY) शुरू हो रहा है...");
        ensureJarvisRunningAsync(() -> {
            try {
                String baseUrl = prefs.getTermuxHttpUrl();
                JSONObject req = new JSONObject()
                        .put("goal", goal.trim())
                        .put("cwd", (cwd == null || cwd.trim().isEmpty()) ? "auto2d-studio" : cwd.trim())
                        .put("maxRounds", Math.max(1, Math.min(8, maxRounds)))
                        .put("autoRebuildApk", autoRebuildApk)
                        .put("model", prefs.getAgyModel())
                        .put("effort", prefs.getAgyEffort());
                HttpJson.Resp r = HttpJson.postJson(baseUrl + "/api/missions/start", null, req.toString(), 15000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false,\"error\":\"Termux core offline\"}";
                act.emitJs("window.onLongMissionUpdate && window.onLongMissionUpdate(" + out + ");");
                listLongMissions();
            } catch (Exception e) {
                toast("Mission start error: " + e.getMessage());
            }
        });
    }

    @JavascriptInterface
    public void steerLongMission(String missionId, String message) {
        if (message == null || message.trim().isEmpty()) return;
        new Thread(() -> {
            try {
                String id = (missionId == null || missionId.trim().isEmpty()) ? "latest" : Uri.encode(missionId.trim());
                String body = new JSONObject().put("message", message.trim()).toString();
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/missions/" + id + "/message", null, body, 10000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false}";
                act.emitJs("window.onLongMissionUpdate && window.onLongMissionUpdate(" + out + ");");
                listLongMissions();
            } catch (Exception e) {
                toast("Steer error: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void stopLongMission(String missionId) {
        new Thread(() -> {
            try {
                String id = (missionId == null || missionId.trim().isEmpty()) ? "latest" : Uri.encode(missionId.trim());
                HttpJson.Resp r = HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/missions/" + id + "/stop", null, "{}", 8000);
                String out = (r.ok && r.body != null) ? r.body : "{\"success\":false}";
                act.emitJs("window.onLongMissionUpdate && window.onLongMissionUpdate(" + out + ");");
                listLongMissions();
                toast("🛑 Long Mission रोका गया।");
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public String setVoiceConfig(String ttsProvider, String elevenVoiceId, String jarvisVoice, String elevenKey) {
        try {
            if (ttsProvider != null && !ttsProvider.trim().isEmpty()) {
                prefs.setTtsProvider(ttsProvider.trim());
            }
            if (elevenVoiceId != null && !elevenVoiceId.trim().isEmpty()) {
                prefs.setElevenLabsVoiceId(elevenVoiceId.trim());
            }
            if (jarvisVoice != null && !jarvisVoice.trim().isEmpty()) {
                prefs.setJarvisVoiceName(jarvisVoice.trim());
            }
            if (elevenKey != null && !elevenKey.trim().isEmpty()) {
                prefs.setElevenLabsKey(elevenKey.trim());
            }
            act.emitJs("window.refreshStudioState && window.refreshStudioState();");
            return new JSONObject()
                .put("ok", true)
                .put("ttsProvider", prefs.getTtsProvider())
                .put("elevenLabsVoiceId", prefs.getElevenLabsVoiceId())
                .put("jarvisVoiceName", prefs.getJarvisVoiceName())
                .toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}";
        }
    }

    @JavascriptInterface
    public String getOfflineVoiceStatus() {
        return OfflineSherpaTts.getStatusJson(act);
    }

    @JavascriptInterface
    public String downloadOfflineVoicePack(String packId) {
        final String pid = (packId == null || packId.trim().isEmpty()) ? "piper_rohan" : packId.trim();
        new Thread(() -> {
            java.io.File dir = OfflineSherpaTts.ensurePackInstalled(act, pid, true, (pct, stage) ->
                act.emitJs("window.onOfflineVoiceProgress && window.onOfflineVoiceProgress("
                    + JSONObject.quote(pid) + "," + pct + "," + JSONObject.quote(stage) + ");")
            );
            boolean ok = dir != null;
            act.emitJs("window.onOfflineVoiceProgress && window.onOfflineVoiceProgress("
                + JSONObject.quote(pid) + "," + (ok ? 100 : -1) + ","
                + JSONObject.quote(ok ? "Offline neural voice ready!" : "Download failed — check network") + ");");
        }, "jarvis-sherpa-dl").start();
        return "{\"started\":true}";
    }

    @JavascriptInterface
    public String shareChatExport(String mode) {
        try {
            JSONArray hist = prefs.getPersistentChatArray();
            String title = (currentScript != null && currentScript.title != null && !currentScript.title.trim().isEmpty())
                    ? currentScript.title.trim() : "JARVIS AI Chat";
            String safeSlug = title.replaceAll("[^a-zA-Z0-9_-]+", "_");
            if (safeSlug.length() > 28) safeSlug = safeSlug.substring(0, 28);
            if (safeSlug.isEmpty()) safeSlug = "chat";

            JSONArray slimMsgs = new JSONArray();
            int startIdx = Math.max(0, hist.length() - 20);
            for (int i = startIdx; i < hist.length(); i++) {
                JSONObject m = hist.optJSONObject(i);
                if (m == null) continue;
                slimMsgs.put(new JSONObject()
                    .put("role", m.optString("role", "user"))
                    .put("content", m.optString("text", m.optString("content", "")))
                    .put("ts", m.optLong("ts", 0L)));
            }
            JSONObject pkg = new JSONObject()
                .put("ok", true)
                .put("format", "jarvis_chat_v1")
                .put("thread", new JSONObject().put("title", title))
                .put("messages", slimMsgs);
            String deepB64 = Base64.encodeToString(
                pkg.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            String deepUrl = deepB64.length() <= 3400
                ? ("jarvisai://chat?d=" + deepB64)
                : "https://jarvis-app-one-amber.vercel.app";

            String mNorm = mode == null ? "html" : mode.trim().toLowerCase(Locale.US);
            if ("copy_link".equals(mNorm)) {
                ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("JARVIS AI Chat Link", deepUrl));
                toast("🔗 Chat import link copied!");
                return new JSONObject().put("ok", true).put("link", deepUrl).put("message", "Open-chat link copied!").toString();
            }

            if ("portal".equals(mNorm)) {
                String pText = "JARVIS AI v6.9.7 — Open on any phone (Zero-Key Ready + Mutual JarvisOS MCP + Google Sign-In):\nhttps://ik7800239-ui.github.io/Jarvis-app/";
                act.runOnUiThread(() -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT, "JARVIS AI APK & Portal");
                    send.putExtra(Intent.EXTRA_TEXT, pText);
                    send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(Intent.createChooser(send, "Share JARVIS AI Portal"));
                });
                return new JSONObject().put("ok", true).put("link", "https://jarvis-app-one-amber.vercel.app").toString();
            }

            if ("json".equals(mNorm)) {
                File outJson = new File(VideoRenderer2D.getVaultDir(act), "share_chat_" + safeSlug + ".jarvischat.json");
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(outJson)) {
                    fos.write(pkg.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                Uri uri = MediaContentProvider.uriForVaultFile(outJson.getName());
                act.runOnUiThread(() -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("application/json");
                    send.putExtra(Intent.EXTRA_SUBJECT, "JARVIS AI Chat: " + title);
                    send.putExtra(Intent.EXTRA_TEXT, "Open in JARVIS AI (https://jarvis-app-one-amber.vercel.app) — tap the attached .jarvischat.json file.");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    act.startActivity(Intent.createChooser(send, "Share JARVIS AI Chat File"));
                });
                return new JSONObject().put("ok", true).put("path", outJson.getAbsolutePath()).toString();
            }

            if ("summary".equals(mNorm)) {
                StringBuilder sb = new StringBuilder("JARVIS AI Chat — ").append(title).append("\n\n");
                for (int i = Math.max(0, slimMsgs.length() - 10); i < slimMsgs.length(); i++) {
                    JSONObject m = slimMsgs.getJSONObject(i);
                    String r = "user".equals(m.optString("role")) ? "You" : "Jarvis";
                    String txt = m.optString("content", "").trim();
                    if (txt.length() > 360) txt = txt.substring(0, 360) + "...";
                    sb.append(r).append(": ").append(txt).append("\n\n");
                }
                sb.append("Download / Open JARVIS AI: https://jarvis-app-one-amber.vercel.app\n");
                if (deepUrl.startsWith("jarvisai://")) sb.append("Instant Import Link: ").append(deepUrl).append("\n");
                final String textOut = sb.toString();
                act.runOnUiThread(() -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT, "JARVIS AI: " + title);
                    send.putExtra(Intent.EXTRA_TEXT, textOut);
                    send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(Intent.createChooser(send, "Share Chat Summary"));
                });
                return new JSONObject().put("ok", true).toString();
            }

            // Default: self-contained HTML Dark Studio Chat Card
            StringBuilder html = new StringBuilder();
            html.append("<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>")
                .append("<title>").append(android.text.TextUtils.htmlEncode(title)).append(" — JARVIS AI</title>")
                .append("<style>body{margin:0;padding:18px;background:#070B18;color:#F8FAFC;font-family:-apple-system,Segoe UI,Roboto,sans-serif;line-height:1.5}")
                .append(".hdr{display:flex;justify-content:space-between;align-items:center;gap:12px;padding:14px 16px;border-radius:16px;background:#111936;border:1px solid rgba(56,189,248,.3);margin-bottom:16px}")
                .append(".btn{display:inline-block;padding:9px 14px;border-radius:10px;background:linear-gradient(135deg,#6366F1,#06B6D4);color:#fff;text-decoration:none;font-weight:700;font-size:13px}")
                .append(".msg{padding:12px 14px;border-radius:14px;margin-bottom:10px;white-space:pre-wrap;word-break:break-word}")
                .append(".user{background:#1E293B;border:1px solid rgba(148,163,184,.25);margin-left:20px}")
                .append(".assistant{background:#0F172A;border:1px solid rgba(99,102,241,.35);margin-right:16px}")
                .append(".role{font-size:11px;font-weight:800;letter-spacing:.6px;text-transform:uppercase;color:#38BDF8;margin-bottom:4px}</style></head><body>")
                .append("<div class='hdr'><div><div style='font-weight:800;font-size:17px'>").append(android.text.TextUtils.htmlEncode(title)).append("</div>")
                .append("<div style='font-size:12px;color:#94A3B8'>Exported from JARVIS AI v6.9.7</div></div>")
                .append("<a class='btn' href='https://jarvis-app-one-amber.vercel.app'>Open / Get App</a></div>");
            for (int i = 0; i < slimMsgs.length(); i++) {
                JSONObject m = slimMsgs.getJSONObject(i);
                boolean isU = "user".equals(m.optString("role"));
                html.append("<div class='msg ").append(isU ? "user" : "assistant").append("'>")
                    .append("<div class='role'>").append(isU ? "User" : "JARVIS AI").append("</div>")
                    .append(android.text.TextUtils.htmlEncode(m.optString("content", ""))).append("</div>");
            }
            html.append("</body></html>");
            File outHtml = new File(VideoRenderer2D.getVaultDir(act), "share_chat_" + safeSlug + ".html");
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(outHtml)) {
                fos.write(html.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            Uri uri = MediaContentProvider.uriForVaultFile(outHtml.getName());
            act.runOnUiThread(() -> {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/html");
                send.putExtra(Intent.EXTRA_SUBJECT, "JARVIS AI Chat: " + title);
                send.putExtra(Intent.EXTRA_TEXT, "JARVIS AI Chat (" + title + ") — Download APK / Open Portal: https://jarvis-app-one-amber.vercel.app");
                send.putExtra(Intent.EXTRA_STREAM, uri);
                send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                act.startActivity(Intent.createChooser(send, "Share JARVIS AI Chat"));
            });
            return new JSONObject().put("ok", true).put("path", outHtml.getAbsolutePath()).toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}";
        }
    }

    private void syncSettingsToJarvisCoreAsync() {
        new Thread(() -> {
            try {
                JSONObject providers = new JSONObject(prefs.getAiProvidersJson());
                JSONObject gem = providers.optJSONObject("gemini");
                if (gem == null) gem = new JSONObject();
                if (!prefs.getGeminiKey().isEmpty()) gem.put("apiKey", prefs.getGeminiKey());
                if (!prefs.getGeminiBackupKeys().isEmpty()) gem.put("backupKeys", prefs.getGeminiBackupKeys());
                if (!prefs.getGeminiModel().isEmpty()) gem.put("model", prefs.getGeminiModel());
                providers.put("gemini", gem);

                JSONObject video = new JSONObject()
                    .put("activeProvider", prefs.getVideoProvider())
                    .put("pexelsKey", prefs.getPexelsKey())
                    .put("pixabayKey", prefs.getPixabayKey())
                    .put("klipyKey", prefs.getKlipyKey())
                    .put("giphyKey", prefs.getGiphyKey())
                    .put("hfVideoToken", prefs.getHfVideoToken())
                    .put("hfVideoModel", prefs.getHfVideoModel())
                    .put("veoModel", prefs.getVeoModel())
                    .put("falKey", prefs.getFalKey())
                    .put("falVideoModel", prefs.getFalVideoModel())
                    .put("replicateKey", prefs.getReplicateKey())
                    .put("replicateVideoModel", prefs.getReplicateVideoModel())
                    .put("pollinationsKey", prefs.getPollinationsKey())
                    .put("pollinationsVideoModel", prefs.getPollinationsVideoModel())
                    .put("customVideoUrl", prefs.getCustomVideoUrl())
                    .put("customVideoKey", prefs.getCustomVideoKey())
                    .put("customVideoModel", prefs.getCustomVideoModel())
                    .put("wireflowWorkflowId", prefs.getWireflowWorkflowId())
                    .put("wireflowKey", prefs.getNamedVideoKey("wireflow"))
                    .put("kieKey", prefs.getNamedVideoKey("kie"))
                    .put("wavespeedKey", prefs.getNamedVideoKey("wavespeed"))
                    .put("piapiKey", prefs.getNamedVideoKey("piapi"))
                    .put("eachlabsKey", prefs.getNamedVideoKey("eachlabs"))
                    .put("minimaxKey", prefs.getNamedVideoKey("minimax"))
                    .put("ai302Key", prefs.getNamedVideoKey("302ai"))
                    .put("lumaKey", prefs.getNamedVideoKey("luma"));

                JSONObject payload = new JSONObject()
                    .put("activeProvider", prefs.getActiveAiProvider())
                    .put("providers", providers)
                    .put("router", new JSONObject()
                        .put("enabled", prefs.isSmartRouterEnabled())
                        .put("autoFallback", prefs.isAiFallbackEnabled()))
                    .put("voice", new JSONObject()
                        .put("narrateSteps", prefs.isNarrateSteps())
                        .put("continuousFollowUp", prefs.isContinuousFollowUp())
                        .put("autoMinimizeSec", prefs.getAutoMinimizeSec())
                        .put("language", "en".equals(prefs.getLang()) ? "en-US" : "hi-IN"))
                    .put("video", video);

                HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/settings", null, payload.toString(), 4000);

                if (!prefs.getGithubToken().isEmpty() || !prefs.getVercelToken().isEmpty() || !prefs.getGoogleCloudApiKey().isEmpty()) {
                    JSONObject dep = new JSONObject()
                        .put("githubToken", prefs.getGithubToken())
                        .put("vercelToken", prefs.getVercelToken())
                        .put("googleApiKey", prefs.getGoogleCloudApiKey());
                    HttpJson.postJson(prefs.getTermuxHttpUrl() + "/api/deploy/tokens", null, dep.toString(), 5000);
                }
            } catch (Exception ignored) {}
        }).start();
    }

    @JavascriptInterface
    public void syncDeployTokensFromCore() {
        new Thread(() -> {
            try {
                HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/deploy/sync-bundle", null, 5000);
                if (r.ok && r.body != null) {
                    JSONObject j = new JSONObject(r.body);
                    if (!j.optString("githubToken", "").isEmpty()) prefs.setGithubToken(j.optString("githubToken", ""));
                    if (!j.optString("vercelToken", "").isEmpty()) prefs.setVercelToken(j.optString("vercelToken", ""));
                    if (!j.optString("googleApiKey", "").isEmpty()) prefs.setGoogleCloudApiKey(j.optString("googleApiKey", ""));
                    toast("✅ GitHub + Vercel + Google Keys Core से Sync हो गईं!");
                    act.emitJs("refreshState && refreshState();");
                } else {
                    toast("⚠️ Termux Core (8080) चालू नहीं है");
                }
            } catch (Exception e) {
                toast("Sync त्रुटि: " + e.getMessage());
            }
        }).start();
    }

    @JavascriptInterface
    public void testCloudDeployStatus() {
        new Thread(() -> {
            try {
                HttpJson.Resp r = HttpJson.get(prefs.getTermuxHttpUrl() + "/api/deploy/status?live=1", null, 9000);
                if (r.ok && r.body != null) {
                    JSONObject j = new JSONObject(r.body);
                    JSONObject gh = j.optJSONObject("github");
                    JSONObject vc = j.optJSONObject("vercel");
                    String msg = "GitHub: " + (gh != null && gh.optBoolean("ok") ? "✅ " + gh.optString("login") : "❌")
                        + " | Vercel: " + (vc != null && vc.optBoolean("ok") ? "✅ " + vc.optString("username") : "❌");
                    toast(msg);
                    return;
                }
                boolean hasGh = !prefs.getGithubToken().isEmpty();
                boolean hasVc = !prefs.getVercelToken().isEmpty();
                toast("Local APK Keys — GitHub: " + (hasGh ? "✅" : "❌") + " | Vercel: " + (hasVc ? "✅" : "❌"));
            } catch (Exception e) {
                toast("Test त्रुटि: " + e.getMessage());
            }
        }).start();
    }

    private String encodeTinyThumbDataUri(File tf) {
        if (tf == null || !tf.exists()) return "";
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 4;
            Bitmap bmp = BitmapFactory.decodeFile(tf.getAbsolutePath(), opts);
            if (bmp == null) return "";
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 72, bos);
            bmp.recycle();
            return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }
}
