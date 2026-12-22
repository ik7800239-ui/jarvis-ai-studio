package com.auto2d.studio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import com.example.jarvis.R;

public class AutoPilotService extends Service {

    private static final String CH_ID = "auto2d_autopilot_ch";
    private static final int NOTIF_ID = 901;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureChannel();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, buildNotif("Auto2D ऑटो-पायलट शुरू हो रहा है..."), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, buildNotif("Auto2D ऑटो-पायलट शुरू हो रहा है..."));
        }
        boolean doUpload = intent == null || intent.getBooleanExtra("auto_upload", true);
        boolean fromAlarm = intent != null && intent.getBooleanExtra("from_alarm", false);

        new Thread(() -> {
            StudioPrefs prefs = new StudioPrefs(this);
            CampaignQueue.PlannedPost due = CampaignQueue.findDueForNow(prefs);
            try {
                int epIdx = prefs.nextEpisodeIndex(StoryScript.bankCount());
                StoryScript script = null;
                java.io.File mp4ToUpload = null;
                String songSource = null;
                String songName = null;

                if (due != null) {
                    prefs.addLog("शेड्यूल्ड क्यू रन [" + due.id + "]: " + due.date);
                    int th = due.theme >= 0 ? due.theme : prefs.getTheme();
                    int dur = due.durationSec >= 8 ? due.durationSec : prefs.getDurationSec();
                    int asp = due.aspect >= 0 ? due.aspect : prefs.getAspect();
                    if (!due.songSource.isEmpty()) {
                        songSource = due.songSource;
                        songName = due.songName;
                    }

                    if (!due.vaultFile.isEmpty()) {
                        mp4ToUpload = resolveVaultFile(due.vaultFile);
                        if (mp4ToUpload != null && mp4ToUpload.exists()) {
                            script = StoryScript.fromSavedOrBank(prefs);
                            if (!due.title.isEmpty()) script.title = due.title;
                            else if (!due.topic.isEmpty()) script.title = due.topic;
                            prefs.addLog("क्यू से मौजूदा वीडियो अपलोड हो रहा है: " + mp4ToUpload.getName());
                        }
                    }

                    if (mp4ToUpload == null) {
                        script = buildScriptForPlanOrCampaign(prefs, due.title, due.topic, due.scenesJson, th, dur, asp, epIdx);
                    }
                } else {
                    String campTopic = prefs.getCampaignTopic();
                    int campLeft = prefs.getCampaignDaysLeft();
                    int campTotal = prefs.getCampaignDaysTotal();
                    int campTheme = prefs.getCampaignTheme() >= 0 ? prefs.getCampaignTheme() : prefs.getTheme();
                    if (!prefs.getCampaignSongSource().isEmpty()) {
                        songSource = prefs.getCampaignSongSource();
                        songName = prefs.getCampaignSongName();
                    }
                    if (campTotal > 0 && campLeft > 0 && !campTopic.isEmpty()) {
                        int dayNum = (campTotal - campLeft) + 1;
                        String dayTopic = campTopic + " (Day " + dayNum + ")";
                        script = buildScriptForPlanOrCampaign(prefs, "", dayTopic, "", campTheme, prefs.getDurationSec(), prefs.getAspect(), epIdx);
                    } else if (prefs.isAutoTrendMode()) {
                        java.util.List<TrendRadar.TrendItem> trends = TrendRadar.fetchLiveTrends(prefs, prefs.getTrendGeo());
                        TrendRadar.TrendItem chosen = trends.get(epIdx % trends.size());
                        script = TrendRadar.buildScriptForTrend(prefs, chosen.topic, campTheme >= 0 ? campTheme : chosen.suggestedTheme);
                    } else {
                        script = StoryScript.generateWithGeminiOrFallback(prefs, epIdx);
                    }
                }

                if (mp4ToUpload == null) {
                    prefs.addLog("ऑटो-पायलट रेंडर शुरू: " + script.title + " (" + script.durationSec + "s)");
                    VideoRenderer2D.RenderResult res = VideoRenderer2D.render(this, prefs, script, songSource, songName, (pct, stage) ->
                        updateNotif("रेंडरिंग " + pct + "%: " + stage)
                    );
                    mp4ToUpload = res.mp4File;
                }

                StringBuilder summary = new StringBuilder("हो गया: ").append(script.title);
                if (doUpload) {
                    if (prefs.isYtAutoUpload() && prefs.isYtConnected()) {
                        updateNotif("YouTube पर अपलोड हो रहा है...");
                        SocialUploader.UploadOutcome yt = SocialUploader.uploadToYouTube(prefs, mp4ToUpload, script);
                        summary.append(" | YT: ").append(yt.ok ? "OK" : yt.message);
                    }
                    if (prefs.isIgAutoUpload() && prefs.isIgConnected()) {
                        updateNotif("Instagram Reels पर अपलोड हो रहा है...");
                        SocialUploader.UploadOutcome ig = SocialUploader.uploadToInstagramReels(prefs, mp4ToUpload, script);
                        summary.append(" | IG: ").append(ig.ok ? "OK" : ig.message);
                    }
                    if (prefs.isFbAutoUpload() && prefs.isFbConnected()) {
                        updateNotif("Facebook Reels पर अपलोड हो रहा है...");
                        SocialUploader.UploadOutcome fb = SocialUploader.uploadToFacebookReels(prefs, mp4ToUpload, script);
                        summary.append(" | FB: ").append(fb.ok ? "OK" : fb.message);
                    }
                    if (prefs.isWebhookAuto() && prefs.isWebhookConnected()) {
                        updateNotif("Creator Webhook भेजा जा रहा है...");
                        SocialUploader.UploadOutcome wh = SocialUploader.triggerCreatorWebhook(prefs, mp4ToUpload, script);
                        summary.append(" | Hook: ").append(wh.ok ? "OK" : wh.message);
                    }
                }

                String todayStamp = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
                prefs.setLastAutoUploadDate(todayStamp);

                if (due != null) {
                    CampaignQueue.markStatus(prefs, due.id, "DONE", summary.toString());
                }
                if (fromAlarm && prefs.getCampaignDaysLeft() > 0) {
                    int rem = prefs.decrementCampaignDay();
                    if (rem == 0) {
                        summary.append(" | 🎉 कैंपेन पूरा (ऑटो-स्टॉप)");
                        prefs.addLog("🎉 " + prefs.getCampaignDaysTotal() + "-दिन का कैंपेन सफलतापूर्वक पूरा हो गया!");
                    } else if (rem > 0) {
                        summary.append(" | ").append(rem).append(" दिन बाकी");
                        prefs.addLog("📆 कैंपेन: अब " + rem + " दिन बाकी हैं।");
                    }
                }

                prefs.setLastRunSummary(summary.toString());
                updateNotif(summary.toString());
                OAuthManager.notifyAuthChanged(this);
            } catch (Exception e) {
                if (due != null) {
                    CampaignQueue.markStatus(prefs, due.id, "FAILED", String.valueOf(e.getMessage()));
                }
                prefs.setLastRunSummary("ऑटो-रन त्रुटि: " + e.getMessage());
                prefs.addLog("ऑटो-पायलट त्रुटि: " + e.getMessage());
                updateNotif("त्रुटि: " + e.getMessage());
            } finally {
                DailyScheduler.applySchedule(this, prefs);
                stopForeground(false);
                stopSelf(startId);
            }
        }).start();

        return START_NOT_STICKY;
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CH_ID, "Auto2D Auto-Pilot", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotif(String text) {
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            ? new Notification.Builder(this, CH_ID)
            : new Notification.Builder(this);
        return b.setContentTitle("CineForge 3D — JARVIS AI")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_studio)
            .build();
    }

    private void updateNotif(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_ID, buildNotif(text));
    }

    private java.io.File resolveVaultFile(String spec) {
        java.io.File dir = VideoRenderer2D.getVaultDir(this);
        if (!"LATEST".equalsIgnoreCase(spec)) {
            return new java.io.File(dir, spec);
        }
        java.io.File[] mp4s = dir.listFiles((d, name) -> name.endsWith(".mp4"));
        if (mp4s == null || mp4s.length == 0) return null;
        java.util.Arrays.sort(mp4s, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return mp4s[0];
    }

    private StoryScript buildScriptForPlanOrCampaign(
        StudioPrefs prefs, String title, String topic, String scenesJson,
        int theme, int durationSec, int aspect, int epIdx
    ) {
        if (scenesJson != null && !scenesJson.trim().isEmpty()) {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(scenesJson);
                if (arr.length() > 0) {
                    StoryScript s = new StoryScript();
                    s.title = !title.isEmpty() ? title : (!topic.isEmpty() ? topic : "Auto2D Planned Video");
                    s.language = prefs.getLang();
                    s.theme = theme;
                    s.aspectMode = aspect;
                    s.bgmMood = prefs.getBgm();
                    s.durationSec = durationSec;
                    for (int i = 0; i < Math.min(4, arr.length()); i++) {
                        org.json.JSONObject sc = arr.getJSONObject(i);
                        String narr = sc.optString("narration", "");
                        s.scenes.add(new StoryScript.Scene(
                            sc.optString("badge", "SCENE " + (i + 1)),
                            narr,
                            sc.optString("subtitle", narr),
                            i
                        ));
                    }
                    return s;
                }
            } catch (Exception ignored) {}
        }

        String useTopic = !topic.isEmpty() ? topic : title;
        if (!useTopic.isEmpty()) {
            if (prefs.isUseGemini() && !prefs.getGeminiKey().isEmpty()) {
                StoryScript ai = StoryScript.generateWithGeminiTopic(prefs, useTopic, theme);
                if (ai != null) {
                    ai.theme = theme;
                    ai.durationSec = durationSec;
                    ai.aspectMode = aspect;
                    if (!title.isEmpty()) ai.title = title;
                    return ai;
                }
            }
            boolean en = "en".equals(prefs.getLang());
            StoryScript s = new StoryScript();
            s.title = !title.isEmpty() ? title : (useTopic.length() > 40 ? useTopic.substring(0, 40) : useTopic);
            s.language = prefs.getLang();
            s.theme = theme;
            s.aspectMode = aspect;
            s.bgmMood = prefs.getBgm();
            s.durationSec = durationSec;
            if (en) {
                s.scenes.add(new StoryScript.Scene("HOOK", "Let us explore " + s.title + " in seconds.", s.title, 0));
                s.scenes.add(new StoryScript.Scene("INSIGHT", "Every great result starts with consistent daily action.", "Consistent Action", 1));
                s.scenes.add(new StoryScript.Scene("KEY POINT", "Stay focused on what truly moves the needle today.", "Stay Focused Today", 2));
                s.scenes.add(new StoryScript.Scene("OUTRO", "Follow for the next daily video automatically.", "Follow For More!", 3));
            } else {
                s.scenes.add(new StoryScript.Scene("शुरुआत", "आज बात करते हैं: " + s.title + " के बारे में।", s.title, 0));
                s.scenes.add(new StoryScript.Scene("मुख्य बात", "छोटे पर लगातार कदम ही सबसे बड़ा बदलाव लाते हैं।", "लगातार आगे बढ़ें", 1));
                s.scenes.add(new StoryScript.Scene("स्मार्ट टिप", "सही समय और सही दिशा के साथ मेहनत का असर दोगुना होता है।", "सही दिशा = जीत", 2));
                s.scenes.add(new StoryScript.Scene("अगला भाग", "कल फिर मिलेंगे एक नए वीडियो के साथ—चैनल को फॉलो करें।", "फॉलो और शेयर करें!", 3));
            }
            return s;
        }
        return StoryScript.generateWithGeminiOrFallback(prefs, epIdx);
    }
}
