package com.auto2d.studio;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class StudioPrefs {
    private static final String PREF_NAME = "auto2d_studio_prefs";

    private static final String K_THEME = "video_theme";
    private static final String K_ASPECT = "video_aspect";
    private static final String K_DURATION_SEC = "video_duration_sec";
    private static final String K_LANG = "video_lang";
    private static final String K_BGM = "video_bgm";
    private static final String K_TTS_SPEED = "tts_speed_pct";
    private static final String K_TTS_PITCH = "tts_pitch_pct";
    private static final String K_EPISODE_IDX = "episode_idx";
    private static final String K_CUSTOM_SCRIPT = "custom_script_json";

    // YouTube OAuth & Upload
    private static final String K_YT_CLIENT_ID = "yt_client_id";
    private static final String K_YT_ACCESS = "yt_access_token";
    private static final String K_YT_REFRESH = "yt_refresh_token";
    private static final String K_YT_CHANNEL = "yt_channel_name";
    private static final String K_YT_AUTO = "yt_auto_upload";
    private static final String K_YT_PRIVACY = "yt_privacy";
    private static final String K_YT_PKCE_VERIFIER = "yt_pkce_verifier";

    // Instagram & Facebook (Meta Graph API)
    private static final String K_IG_APP_ID = "ig_app_id";
    private static final String K_IG_BRIDGE_URL = "ig_bridge_url";
    private static final String K_IG_APP_SECRET = "ig_app_secret";
    private static final String K_IG_ACCESS = "ig_access_token";
    private static final String K_IG_USER_ID = "ig_user_id";
    private static final String K_IG_USERNAME = "ig_username";
    private static final String K_IG_AUTO = "ig_auto_upload";

    private static final String K_FB_PAGE_ID = "fb_page_id";
    private static final String K_FB_PAGE_NAME = "fb_page_name";
    private static final String K_FB_PAGE_TOKEN = "fb_page_token";
    private static final String K_FB_AUTO = "fb_auto_upload";

    // Universal Creator Automation Webhook (Zapier / n8n / Make / TryPost)
    private static final String K_WEBHOOK_URL = "creator_webhook_url";
    private static final String K_WEBHOOK_TOKEN = "creator_webhook_token";
    private static final String K_WEBHOOK_AUTO = "creator_webhook_auto";

    // Daily Schedule & Multi-Day Campaign / Date Queue
    private static final String K_SCHED_ENABLED = "sched_enabled";
    private static final String K_SCHED_HOUR = "sched_hour";
    private static final String K_SCHED_MIN = "sched_min";
    private static final String K_LAST_RUN = "last_auto_run";
    private static final String K_CAMP_TOTAL = "campaign_days_total";
    private static final String K_CAMP_LEFT = "campaign_days_left";
    private static final String K_CAMP_TOPIC = "campaign_topic";
    private static final String K_CAMP_THEME = "campaign_theme";
    private static final String K_CAMP_SONG_NAME = "campaign_song_name";
    private static final String K_CAMP_SONG_SOURCE = "campaign_song_source";
    private static final String K_PLAN_QUEUE = "planned_queue_json";

    // Multi-Provider AI Engine & Music Track
    private static final String K_USE_GEMINI = "use_gemini";
    private static final String K_GEMINI_KEY = "gemini_api_key";
    private static final String K_GEMINI_BACKUP_KEYS = "gemini_backup_keys";
    private static final String K_GEMINI_MODEL = "gemini_model";
    private static final String K_ACTIVE_AI_PROVIDER = "active_ai_provider";
    private static final String K_AI_FALLBACK = "ai_auto_fallback";
    private static final String K_AI_PROVIDERS_JSON = "ai_providers_json";
    private static final String K_FETCHED_MODELS = "fetched_google_models";

    // Multi-Provider AI & Free 2D Video Studio
    private static final String K_VIDEO_PROVIDER = "video_provider_id";
    private static final String K_PEXELS_KEY = "video_pexels_key";
    private static final String K_PIXABAY_KEY = "video_pixabay_key";
    private static final String K_KLIPY_KEY = "video_klipy_key";
    private static final String K_GIPHY_KEY = "video_giphy_key";
    private static final String K_HF_VIDEO_TOKEN = "video_hf_token";
    private static final String K_HF_VIDEO_MODEL = "video_hf_model";
    private static final String K_VEO_MODEL = "video_veo_model";
    private static final String K_FAL_KEY = "video_fal_key";
    private static final String K_FAL_MODEL = "video_fal_model";
    private static final String K_REPLICATE_KEY = "video_replicate_key";
    private static final String K_REPLICATE_MODEL = "video_replicate_model";
    private static final String K_POLLINATIONS_KEY = "video_pollinations_key";
    private static final String K_POLLINATIONS_VIDEO_MODEL = "video_pollinations_model";
    private static final String K_CUSTOM_VIDEO_URL = "video_custom_url";
    private static final String K_CUSTOM_VIDEO_KEY = "video_custom_key";
    private static final String K_CUSTOM_VIDEO_MODEL = "video_custom_model";
    private static final String K_AUTO_TREND = "auto_trend_mode";
    private static final String K_TREND_GEO = "trend_geo";
    private static final String K_SONG_NAME = "selected_song_name";
    private static final String K_SONG_SOURCE = "selected_song_source"; // URL or local file path

    // Zero-reinstall Hot-Sync UI bundle
    private static final String K_LIVE_BUNDLE_URL = "live_bundle_url";
    private static final String K_SAF_TREE_URI = "saf_tree_uri";
    private static final String K_BUNDLE_UPDATED_AT = "bundle_updated_at";

    private static final String K_LOGS = "studio_logs";

    private final Context appCtx;
    private final SharedPreferences sp;

    public StudioPrefs(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.sp = this.appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public int getTheme() { return sp.getInt(K_THEME, 4); } // Default 3D Poly Pro!
    public void setTheme(int v) { sp.edit().putInt(K_THEME, Math.max(0, Math.min(5, v))).apply(); }

    public int getContentFormat() { return sp.getInt("video_content_format", 0); }
    public void setContentFormat(int v) { sp.edit().putInt("video_content_format", Math.max(0, Math.min(5, v))).apply(); }

    public int getAspect() { return sp.getInt(K_ASPECT, 0); }
    public void setAspect(int v) { sp.edit().putInt(K_ASPECT, v == 1 ? 1 : 0).apply(); }

    public int getDurationSec() { return sp.getInt(K_DURATION_SEC, 16); }
    public void setDurationSec(int sec) {
        sp.edit().putInt(K_DURATION_SEC, Math.max(8, Math.min(60, sec))).apply();
    }

    public String getLang() { return sp.getString(K_LANG, "hi"); }
    public void setLang(String v) { sp.edit().putString(K_LANG, "en".equals(v) ? "en" : "hi").apply(); }

    public int getBgm() { return sp.getInt(K_BGM, 1); }
    public void setBgm(int v) { sp.edit().putInt(K_BGM, Math.max(0, Math.min(3, v))).apply(); }

    public int getTtsSpeedPct() { return sp.getInt(K_TTS_SPEED, 100); }
    public void setTtsSpeedPct(int v) { sp.edit().putInt(K_TTS_SPEED, Math.max(60, Math.min(160, v))).apply(); }

    public int getTtsPitchPct() { return sp.getInt(K_TTS_PITCH, 100); }
    public void setTtsPitchPct(int v) { sp.edit().putInt(K_TTS_PITCH, Math.max(70, Math.min(140, v))).apply(); }

    public int getEpisodeIndex() { return sp.getInt(K_EPISODE_IDX, 0); }
    public void setEpisodeIndex(int idx) { sp.edit().putInt(K_EPISODE_IDX, Math.max(0, idx)).apply(); }
    public int nextEpisodeIndex(int total) {
        int cur = getEpisodeIndex();
        int next = (cur + 1) % Math.max(1, total);
        sp.edit().putInt(K_EPISODE_IDX, next).apply();
        return cur;
    }

    public String getCustomScriptJson() { return sp.getString(K_CUSTOM_SCRIPT, ""); }
    public void setCustomScriptJson(String json) { sp.edit().putString(K_CUSTOM_SCRIPT, json == null ? "" : json).apply(); }

    public static final String DEFAULT_YT_CLIENT_ID = "749411115243-87qnnv7pmknvdblomjq06otbam91ui9s.apps.googleusercontent.com";
    private static final String OLD_WEB_CLIENT_ID = "749411115243-15vdcmu6d1proh17mbjh751pis78iv6f.apps.googleusercontent.com";

    public String getYtClientId() {
        String val = sp.getString(K_YT_CLIENT_ID, DEFAULT_YT_CLIENT_ID);
        if (OLD_WEB_CLIENT_ID.equals(val)) {
            sp.edit().putString(K_YT_CLIENT_ID, DEFAULT_YT_CLIENT_ID).apply();
            return DEFAULT_YT_CLIENT_ID;
        }
        return val;
    }
    public void setYtClientId(String v) { sp.edit().putString(K_YT_CLIENT_ID, trim(v)).apply(); }

    public String getYtAccessToken() { return sp.getString(K_YT_ACCESS, ""); }
    public String getYtRefreshToken() { return sp.getString(K_YT_REFRESH, ""); }
    public String getYtChannelName() { return sp.getString(K_YT_CHANNEL, ""); }
    public boolean isYtConnected() {
        return !getYtAccessToken().isEmpty() || !getYtRefreshToken().isEmpty();
    }

    public void saveYtAuth(String access, String refresh, String channel) {
        SharedPreferences.Editor ed = sp.edit().putString(K_YT_ACCESS, trim(access));
        if (refresh != null && !refresh.trim().isEmpty()) {
            ed.putString(K_YT_REFRESH, refresh.trim());
        }
        if (channel != null && !channel.trim().isEmpty()) {
            ed.putString(K_YT_CHANNEL, channel.trim());
        }
        ed.apply();
    }

    public void clearYtAuth() {
        sp.edit().remove(K_YT_ACCESS).remove(K_YT_REFRESH).remove(K_YT_CHANNEL).apply();
    }

    // Unified Google OAuth & Scopes
    public String getGoogleAccessToken() { return sp.getString("google_ws_access", ""); }
    public String getGoogleRefreshToken() { return sp.getString("google_ws_refresh", ""); }
    public String getGoogleEmail() { return sp.getString("google_ws_email", ""); }
    public String getGoogleName() { return sp.getString("google_ws_name", ""); }
    public String getGoogleScopes() { return sp.getString("google_ws_scopes", ""); }
    public void saveGoogleScopes(String s) { sp.edit().putString("google_ws_scopes", trim(s)).apply(); }
    public boolean isGoogleWorkspaceConnected() {
        return !getGoogleAccessToken().isEmpty() || !getGoogleRefreshToken().isEmpty();
    }
    public boolean isGoogleBasicConnected() {
        return isGoogleWorkspaceConnected() || isYtConnected();
    }
    public void saveGoogleWorkspaceAuth(String access, String refresh, String email, String name) {
        SharedPreferences.Editor ed = sp.edit().putString("google_ws_access", trim(access));
        if (refresh != null && !refresh.trim().isEmpty()) ed.putString("google_ws_refresh", refresh.trim());
        if (email != null && !email.trim().isEmpty()) ed.putString("google_ws_email", email.trim());
        if (name != null && !name.trim().isEmpty()) ed.putString("google_ws_name", name.trim());
        ed.apply();
    }
    public void clearGoogleWorkspaceAuth() {
        sp.edit().remove("google_ws_access").remove("google_ws_refresh").remove("google_ws_email").remove("google_ws_name").remove("google_ws_scopes").apply();
    }

    public boolean isYtAutoUpload() { return sp.getBoolean(K_YT_AUTO, true); }
    public void setYtAutoUpload(boolean v) { sp.edit().putBoolean(K_YT_AUTO, v).apply(); }

    public String getYtPrivacy() { return sp.getString(K_YT_PRIVACY, "public"); }
    public void setYtPrivacy(String v) { sp.edit().putString(K_YT_PRIVACY, v).apply(); }

    public String getYtPkceVerifier() { return sp.getString(K_YT_PKCE_VERIFIER, ""); }
    public void setYtPkceVerifier(String v) { sp.edit().putString(K_YT_PKCE_VERIFIER, v).apply(); }

    public String getIgAppId() { return sp.getString(K_IG_APP_ID, ""); }
    public void setIgAppId(String v) { sp.edit().putString(K_IG_APP_ID, trim(v)).apply(); }

    public String getIgBridgeUrl() { return sp.getString(K_IG_BRIDGE_URL, ""); }
    public void setIgBridgeUrl(String v) { sp.edit().putString(K_IG_BRIDGE_URL, trim(v)).apply(); }

    public String getIgAppSecret() { return sp.getString(K_IG_APP_SECRET, ""); }
    public void setIgAppSecret(String v) { sp.edit().putString(K_IG_APP_SECRET, trim(v)).apply(); }

    public String getIgAccessToken() { return sp.getString(K_IG_ACCESS, ""); }
    public String getIgUserId() { return sp.getString(K_IG_USER_ID, ""); }
    public String getIgUsername() { return sp.getString(K_IG_USERNAME, ""); }
    public boolean isIgConnected() {
        return !getIgAccessToken().isEmpty() && !getIgUserId().isEmpty();
    }

    public void saveIgAuth(String token, String userId, String username) {
        sp.edit()
            .putString(K_IG_ACCESS, trim(token))
            .putString(K_IG_USER_ID, trim(userId))
            .putString(K_IG_USERNAME, trim(username))
            .apply();
    }

    public void clearIgAuth() {
        sp.edit().remove(K_IG_ACCESS).remove(K_IG_USER_ID).remove(K_IG_USERNAME).apply();
    }

    public boolean isIgAutoUpload() { return sp.getBoolean(K_IG_AUTO, true); }
    public void setIgAutoUpload(boolean v) { sp.edit().putBoolean(K_IG_AUTO, v).apply(); }

    public String getFbPageId() { return sp.getString(K_FB_PAGE_ID, ""); }
    public String getFbPageName() { return sp.getString(K_FB_PAGE_NAME, ""); }
    public String getFbPageToken() { return sp.getString(K_FB_PAGE_TOKEN, ""); }
    public boolean isFbConnected() {
        return !getFbPageId().isEmpty() && !getFbPageToken().isEmpty();
    }

    public void saveFbAuth(String pageId, String pageName, String pageToken) {
        sp.edit()
            .putString(K_FB_PAGE_ID, trim(pageId))
            .putString(K_FB_PAGE_NAME, trim(pageName))
            .putString(K_FB_PAGE_TOKEN, trim(pageToken))
            .apply();
    }

    public void clearFbAuth() {
        sp.edit().remove(K_FB_PAGE_ID).remove(K_FB_PAGE_NAME).remove(K_FB_PAGE_TOKEN).apply();
    }

    public boolean isFbAutoUpload() { return sp.getBoolean(K_FB_AUTO, true); }
    public void setFbAutoUpload(boolean v) { sp.edit().putBoolean(K_FB_AUTO, v).apply(); }

    public String getWebhookUrl() { return sp.getString(K_WEBHOOK_URL, ""); }
    public void setWebhookUrl(String v) { sp.edit().putString(K_WEBHOOK_URL, trim(v)).apply(); }
    public String getWebhookToken() { return sp.getString(K_WEBHOOK_TOKEN, ""); }
    public void setWebhookToken(String v) { sp.edit().putString(K_WEBHOOK_TOKEN, trim(v)).apply(); }
    public boolean isWebhookConnected() { return !getWebhookUrl().isEmpty(); }
    public boolean isWebhookAuto() { return sp.getBoolean(K_WEBHOOK_AUTO, true); }
    public void setWebhookAuto(boolean v) { sp.edit().putBoolean(K_WEBHOOK_AUTO, v).apply(); }

    public boolean isScheduleEnabled() { return sp.getBoolean(K_SCHED_ENABLED, false); }
    public void setScheduleEnabled(boolean v) { sp.edit().putBoolean(K_SCHED_ENABLED, v).apply(); }

    public int getScheduleHour() { return sp.getInt(K_SCHED_HOUR, 9); }
    public int getScheduleMinute() { return sp.getInt(K_SCHED_MIN, 0); }
    public void setScheduleTime(int hour, int minute) {
        sp.edit()
            .putInt(K_SCHED_HOUR, Math.max(0, Math.min(23, hour)))
            .putInt(K_SCHED_MIN, Math.max(0, Math.min(59, minute)))
            .apply();
    }

    public String getLastRunSummary() { return sp.getString(K_LAST_RUN, "अभी तक कोई ऑटो-रन नहीं हुआ"); }
    public void setLastRunSummary(String v) { sp.edit().putString(K_LAST_RUN, v).apply(); }

    public int getCampaignDaysTotal() { return sp.getInt(K_CAMP_TOTAL, 0); }
    public int getCampaignDaysLeft() { return sp.getInt(K_CAMP_LEFT, 0); }
    public String getCampaignTopic() { return sp.getString(K_CAMP_TOPIC, ""); }
    public int getCampaignTheme() { return sp.getInt(K_CAMP_THEME, -1); }
    public String getCampaignSongName() { return sp.getString(K_CAMP_SONG_NAME, ""); }
    public String getCampaignSongSource() { return sp.getString(K_CAMP_SONG_SOURCE, ""); }

    public void startCampaign(int days, String topic, int theme, String songName, String songSource) {
        int d = Math.max(1, Math.min(365, days));
        sp.edit()
            .putInt(K_CAMP_TOTAL, d)
            .putInt(K_CAMP_LEFT, d)
            .putString(K_CAMP_TOPIC, trim(topic))
            .putInt(K_CAMP_THEME, theme)
            .putString(K_CAMP_SONG_NAME, trim(songName))
            .putString(K_CAMP_SONG_SOURCE, trim(songSource))
            .putBoolean(K_SCHED_ENABLED, true)
            .apply();
    }

    public int decrementCampaignDay() {
        int left = getCampaignDaysLeft();
        if (left <= 0) return -1;
        int next = left - 1;
        sp.edit().putInt(K_CAMP_LEFT, next).apply();
        if (next == 0) {
            sp.edit().putBoolean(K_SCHED_ENABLED, false).apply();
        }
        return next;
    }

    public void clearCampaign() {
        sp.edit()
            .putInt(K_CAMP_TOTAL, 0)
            .putInt(K_CAMP_LEFT, 0)
            .remove(K_CAMP_TOPIC)
            .remove(K_CAMP_THEME)
            .remove(K_CAMP_SONG_NAME)
            .remove(K_CAMP_SONG_SOURCE)
            .apply();
    }

    public String getPlannedQueueJson() { return sp.getString(K_PLAN_QUEUE, "[]"); }
    public void setPlannedQueueJson(String v) {
        sp.edit().putString(K_PLAN_QUEUE, (v == null || v.trim().isEmpty()) ? "[]" : v).apply();
    }

    public boolean isUseGemini() { return sp.getBoolean(K_USE_GEMINI, false); }
    public void setUseGemini(boolean v) { sp.edit().putBoolean(K_USE_GEMINI, v).apply(); }
    public String getGeminiKey() {
        String raw = sp.getString(K_GEMINI_KEY, "");
        if (raw.contains(",") || raw.contains("\n")) {
            String[] parts = raw.split("[,\\n\\r]+");
            for (String p : parts) {
                if (!p.trim().isEmpty()) return p.trim();
            }
        }
        return raw.trim();
    }
    public void setGeminiKey(String v) { sp.edit().putString(K_GEMINI_KEY, trim(v)).apply(); }

    public String getGeminiBackupKeys() { return sp.getString(K_GEMINI_BACKUP_KEYS, ""); }
    public void setGeminiBackupKeys(String v) { sp.edit().putString(K_GEMINI_BACKUP_KEYS, v == null ? "" : v.trim()).apply(); }

    public java.util.List<String> getGeminiKeyPool() {
        java.util.List<String> pool = new java.util.ArrayList<>();
        String[] sources = { sp.getString(K_GEMINI_KEY, ""), getGeminiBackupKeys() };
        for (String src : sources) {
            if (src == null) continue;
            for (String part : src.split("[,\\n\\r;\\s]+")) {
                String t = part.trim();
                if (!t.isEmpty() && !pool.contains(t)) pool.add(t);
            }
        }
        return pool;
    }

    private static final String K_JARVIS_ACCOUNTS = "jarvis_accounts_json";

    private static String maskApiKey(String key) {
        if (key == null) return "";
        String k = key.trim();
        if (k.length() <= 10) return "••••";
        return k.substring(0, 6) + "…" + k.substring(k.length() - 4);
    }

    private JSONArray loadRawJarvisAccountsLocked() {
        try {
            String raw = sp.getString(K_JARVIS_ACCOUNTS, "[]");
            return new JSONArray((raw == null || raw.trim().isEmpty()) ? "[]" : raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void syncLegacyKeysFromAccountsLocked(JSONArray arr, String preferredActiveKey) {
        String activeKey = preferredActiveKey == null ? "" : preferredActiveKey.trim();
        java.util.List<String> backups = new java.util.ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String k = trim(o.optString("apiKey", ""));
            if (k.isEmpty()) continue;
            if (activeKey.isEmpty()) {
                activeKey = k;
            } else if (!k.equals(activeKey) && !backups.contains(k)) {
                backups.add(k);
            }
        }
        StringBuilder bJoin = new StringBuilder();
        for (int i = 0; i < backups.size(); i++) {
            if (i > 0) bJoin.append(", ");
            bJoin.append(backups.get(i));
        }
        sp.edit()
            .putString(K_JARVIS_ACCOUNTS, arr.toString())
            .putString(K_GEMINI_KEY, activeKey)
            .putString(K_GEMINI_BACKUP_KEYS, bJoin.toString())
            .apply();
    }

    public synchronized void reconcileJarvisAccountsFromLegacyFields() {
        JSONArray arr = loadRawJarvisAccountsLocked();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !trim(o.optString("apiKey", "")).isEmpty()) {
                seen.add(trim(o.optString("apiKey", "")));
            }
        }
        boolean changed = false;
        java.util.List<String> pool = getGeminiKeyPool();
        for (String k : pool) {
            if (!k.isEmpty() && !seen.contains(k)) {
                seen.add(k);
                int idx = arr.length() + 1;
                try {
                    arr.put(new JSONObject()
                        .put("id", "jv_" + Integer.toHexString(k.hashCode()))
                        .put("label", idx == 1 ? "Main Jarvis Key" : ("Backup Key " + idx))
                        .put("apiKey", k)
                        .put("cooldownUntil", 0L)
                        .put("addedAt", System.currentTimeMillis()));
                    changed = true;
                } catch (Exception ignored) {}
            }
        }
        if (changed) {
            sp.edit().putString(K_JARVIS_ACCOUNTS, arr.toString()).apply();
        }
    }

    public synchronized JSONArray getJarvisAccounts() {
        reconcileJarvisAccountsFromLegacyFields();
        JSONArray raw = loadRawJarvisAccountsLocked();
        JSONArray out = new JSONArray();
        String activeKey = getGeminiKey();
        long now = System.currentTimeMillis();
        for (int i = 0; i < raw.length(); i++) {
            JSONObject o = raw.optJSONObject(i);
            if (o == null) continue;
            String k = trim(o.optString("apiKey", ""));
            if (k.isEmpty()) continue;
            long cdUntil = o.optLong("cooldownUntil", 0L);
            long cdSec = cdUntil > now ? Math.max(1L, (cdUntil - now + 999L) / 1000L) : 0L;
            try {
                out.put(new JSONObject()
                    .put("id", o.optString("id", "jv_" + i))
                    .put("label", o.optString("label", "Jarvis Account " + (i + 1)))
                    .put("maskedKey", maskApiKey(k))
                    .put("active", k.equals(activeKey))
                    .put("cooldownSec", cdSec));
            } catch (Exception ignored) {}
        }
        return out;
    }

    public synchronized JSONObject addJarvisAccount(String label, String apiKey) {
        JSONObject res = new JSONObject();
        String cleanKey = trim(apiKey);
        if (cleanKey.isEmpty()) {
            try { return res.put("success", false).put("error", "API Key खाली है"); } catch (Exception e) { return res; }
        }
        reconcileJarvisAccountsFromLegacyFields();
        JSONArray arr = loadRawJarvisAccountsLocked();
        String cleanLabel = trim(label);
        if (cleanLabel.isEmpty()) cleanLabel = "Jarvis Account " + (arr.length() + 1);

        boolean updated = false;
        String entryId = "jv_" + Integer.toHexString(cleanKey.hashCode()) + "_" + (arr.length() + 1);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && cleanKey.equals(trim(o.optString("apiKey", "")))) {
                try {
                    o.put("label", cleanLabel).put("cooldownUntil", 0L);
                    entryId = o.optString("id", entryId);
                    updated = true;
                } catch (Exception ignored) {}
                break;
            }
        }
        if (!updated) {
            try {
                arr.put(new JSONObject()
                    .put("id", entryId)
                    .put("label", cleanLabel)
                    .put("apiKey", cleanKey)
                    .put("cooldownUntil", 0L)
                    .put("addedAt", System.currentTimeMillis()));
            } catch (Exception ignored) {}
        }
        String activeKey = getGeminiKey();
        if (activeKey.isEmpty()) activeKey = cleanKey;
        syncLegacyKeysFromAccountsLocked(arr, activeKey);
        try {
            return res.put("success", true).put("id", entryId).put("label", cleanLabel).put("accounts", getJarvisAccounts());
        } catch (Exception e) { return res; }
    }

    public synchronized JSONObject switchJarvisAccount(String idOrKey) {
        JSONObject res = new JSONObject();
        String q = trim(idOrKey);
        if (q.isEmpty()) {
            try { return res.put("success", false).put("error", "Account ID required"); } catch (Exception e) { return res; }
        }
        reconcileJarvisAccountsFromLegacyFields();
        JSONArray arr = loadRawJarvisAccountsLocked();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String oid = trim(o.optString("id", ""));
            String ok = trim(o.optString("apiKey", ""));
            if (q.equals(oid) || q.equals(ok)) {
                try { o.put("cooldownUntil", 0L); } catch (Exception ignored) {}
                syncLegacyKeysFromAccountsLocked(arr, ok);
                try {
                    return res.put("success", true)
                        .put("id", oid)
                        .put("label", o.optString("label", "Jarvis Account"))
                        .put("maskedKey", maskApiKey(ok))
                        .put("accounts", getJarvisAccounts());
                } catch (Exception e) { return res; }
            }
        }
        try { return res.put("success", false).put("error", "Account not found"); } catch (Exception e) { return res; }
    }

    public synchronized JSONObject deleteJarvisAccount(String idOrKey) {
        reconcileJarvisAccountsFromLegacyFields();
        JSONArray arr = loadRawJarvisAccountsLocked();
        JSONArray next = new JSONArray();
        String activeKey = getGeminiKey();
        String q = trim(idOrKey);
        boolean deletedActive = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String oid = trim(o.optString("id", ""));
            String ok = trim(o.optString("apiKey", ""));
            if (q.equals(oid) || q.equals(ok)) {
                if (ok.equals(activeKey)) deletedActive = true;
                continue;
            }
            next.put(o);
        }
        syncLegacyKeysFromAccountsLocked(next, deletedActive ? "" : activeKey);
        JSONObject res = new JSONObject();
        try {
            return res.put("success", true).put("accounts", getJarvisAccounts());
        } catch (Exception e) { return res; }
    }

    public synchronized void markGeminiKeyCooldown(String apiKey, long cooldownMs) {
        String target = trim(apiKey);
        if (target.isEmpty()) return;
        reconcileJarvisAccountsFromLegacyFields();
        JSONArray arr = loadRawJarvisAccountsLocked();
        long until = System.currentTimeMillis() + Math.max(5000L, cooldownMs);
        boolean changed = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && target.equals(trim(o.optString("apiKey", "")))) {
                try { o.put("cooldownUntil", until); changed = true; } catch (Exception ignored) {}
            }
        }
        if (changed) {
            sp.edit().putString(K_JARVIS_ACCOUNTS, arr.toString()).apply();
        }
    }

    public synchronized java.util.List<String> getReadyGeminiKeyPool() {
        reconcileJarvisAccountsFromLegacyFields();
        JSONArray arr = loadRawJarvisAccountsLocked();
        String activeKey = getGeminiKey();
        long now = System.currentTimeMillis();
        java.util.List<String> ready = new java.util.ArrayList<>();
        java.util.List<String> cooled = new java.util.ArrayList<>();
        if (!activeKey.isEmpty()) {
            boolean activeCooled = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && activeKey.equals(trim(o.optString("apiKey", ""))) && o.optLong("cooldownUntil", 0L) > now) {
                    activeCooled = true;
                }
            }
            if (!activeCooled) ready.add(activeKey);
            else cooled.add(activeKey);
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String k = trim(o.optString("apiKey", ""));
            if (k.isEmpty() || ready.contains(k) || cooled.contains(k)) continue;
            if (o.optLong("cooldownUntil", 0L) > now) cooled.add(k);
            else ready.add(k);
        }
        for (String legacy : getGeminiKeyPool()) {
            if (!ready.contains(legacy) && !cooled.contains(legacy)) ready.add(legacy);
        }
        ready.addAll(cooled);
        return ready;
    }

    public String getActiveAiProvider() { return sp.getString(K_ACTIVE_AI_PROVIDER, "gemini"); }
    public void setActiveAiProvider(String v) {
        String s = trim(v).toLowerCase(Locale.US);
        sp.edit().putString(K_ACTIVE_AI_PROVIDER, s.isEmpty() ? "gemini" : s).apply();
    }

    public boolean isAiFallbackEnabled() { return sp.getBoolean(K_AI_FALLBACK, true); }
    public void setAiFallbackEnabled(boolean v) { sp.edit().putBoolean(K_AI_FALLBACK, v).apply(); }

    public String getAiProvidersJson() { return sp.getString(K_AI_PROVIDERS_JSON, "{}"); }
    public void setAiProvidersJson(String v) {
        sp.edit().putString(K_AI_PROVIDERS_JSON, (v == null || v.trim().isEmpty()) ? "{}" : v).apply();
    }

    public String getVideoProvider() { return sp.getString(K_VIDEO_PROVIDER, "auto_cascade"); }
    public void setVideoProvider(String v) {
        String s = trim(v);
        sp.edit().putString(K_VIDEO_PROVIDER, s.isEmpty() ? "auto_cascade" : s).apply();
    }
    public String getPexelsKey() { return sp.getString(K_PEXELS_KEY, ""); }
    public void setPexelsKey(String v) { sp.edit().putString(K_PEXELS_KEY, trim(v)).apply(); }
    public String getPixabayKey() { return sp.getString(K_PIXABAY_KEY, ""); }
    public void setPixabayKey(String v) { sp.edit().putString(K_PIXABAY_KEY, trim(v)).apply(); }
    public String getKlipyKey() { return sp.getString(K_KLIPY_KEY, ""); }
    public void setKlipyKey(String v) { sp.edit().putString(K_KLIPY_KEY, trim(v)).apply(); }
    public String getGiphyKey() { return sp.getString(K_GIPHY_KEY, ""); }
    public void setGiphyKey(String v) { sp.edit().putString(K_GIPHY_KEY, trim(v)).apply(); }
    public String getHfVideoToken() { return sp.getString(K_HF_VIDEO_TOKEN, ""); }
    public void setHfVideoToken(String v) { sp.edit().putString(K_HF_VIDEO_TOKEN, trim(v)).apply(); }
    public String getHfVideoModel() { return sp.getString(K_HF_VIDEO_MODEL, "Wan-AI/Wan2.1-T2V-1.3B"); }
    public void setHfVideoModel(String v) {
        String s = trim(v);
        sp.edit().putString(K_HF_VIDEO_MODEL, s.isEmpty() ? "Wan-AI/Wan2.1-T2V-1.3B" : s).apply();
    }
    public String getVeoModel() { return sp.getString(K_VEO_MODEL, "veo-2.0-generate-001"); }
    public void setVeoModel(String v) {
        String s = trim(v);
        sp.edit().putString(K_VEO_MODEL, s.isEmpty() ? "veo-2.0-generate-001" : s).apply();
    }
    public String getFalKey() { return sp.getString(K_FAL_KEY, ""); }
    public void setFalKey(String v) { sp.edit().putString(K_FAL_KEY, trim(v)).apply(); }
    public String getFalVideoModel() { return sp.getString(K_FAL_MODEL, "fal-ai/wan/v2.2-a14b/text-to-video"); }
    public void setFalVideoModel(String v) {
        String s = trim(v);
        sp.edit().putString(K_FAL_MODEL, s.isEmpty() ? "fal-ai/wan/v2.2-a14b/text-to-video" : s).apply();
    }
    public String getReplicateKey() { return sp.getString(K_REPLICATE_KEY, ""); }
    public void setReplicateKey(String v) { sp.edit().putString(K_REPLICATE_KEY, trim(v)).apply(); }
    public String getReplicateVideoModel() { return sp.getString(K_REPLICATE_MODEL, "wan-video/wan-2.2-t2v-fast"); }
    public void setReplicateVideoModel(String v) {
        String s = trim(v);
        sp.edit().putString(K_REPLICATE_MODEL, s.isEmpty() ? "wan-video/wan-2.2-t2v-fast" : s).apply();
    }
    public String getPollinationsKey() { return sp.getString(K_POLLINATIONS_KEY, ""); }
    public void setPollinationsKey(String v) { sp.edit().putString(K_POLLINATIONS_KEY, trim(v)).apply(); }
    public String getPollinationsVideoModel() { return sp.getString(K_POLLINATIONS_VIDEO_MODEL, "alibaba/wan-2.2-fast"); }
    public void setPollinationsVideoModel(String v) {
        String s = trim(v);
        sp.edit().putString(K_POLLINATIONS_VIDEO_MODEL, s.isEmpty() ? "alibaba/wan-2.2-fast" : s).apply();
    }
    public String getNamedVideoKey(String id) {
        if (id == null || id.isEmpty()) return "";
        if ("fal".equals(id)) return getFalKey().replaceAll("\\s+", "");
        if ("replicate".equals(id)) return getReplicateKey().replaceAll("\\s+", "");
        if ("pollinations".equals(id)) return getPollinationsKey().replaceAll("\\s+", "");
        if ("hf".equals(id) || "huggingface".equals(id)) return getHfVideoToken().replaceAll("\\s+", "");
        return sp.getString("video_key_" + id, "").replaceAll("\\s+", "");
    }
    public void setNamedVideoKey(String id, String val) {
        if (id == null || id.isEmpty()) return;
        String clean = val == null ? "" : val.replaceAll("\\s+", "").trim();
        if ("fal".equals(id)) { setFalKey(clean); return; }
        if ("replicate".equals(id)) { setReplicateKey(clean); return; }
        if ("pollinations".equals(id)) { setPollinationsKey(clean); return; }
        if ("hf".equals(id) || "huggingface".equals(id)) { setHfVideoToken(clean); return; }
        sp.edit().putString("video_key_" + id, clean).apply();
    }
    public String getNamedVideoModel(String id, String defVal) {
        String s = trim(sp.getString("video_model_" + id, defVal));
        return s.isEmpty() ? defVal : s;
    }
    public void setNamedVideoModel(String id, String val) {
        sp.edit().putString("video_model_" + id, trim(val)).apply();
    }
    public String getWireflowWorkflowId() { return trim(sp.getString("video_wireflow_workflow_id", "")); }
    public void setWireflowWorkflowId(String v) { sp.edit().putString("video_wireflow_workflow_id", trim(v)).apply(); }
    public String getConnectedVideoMcpToken(String sid) {
        JSONArray arr = getStandaloneMcpsArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && sid.equals(o.optString("id", ""))) {
                String t = trim(o.optString("bearerToken", ""));
                if (!t.isEmpty()) return t;
            }
        }
        return "";
    }
    public String getCustomVideoUrl() { return sp.getString(K_CUSTOM_VIDEO_URL, ""); }
    public void setCustomVideoUrl(String v) { sp.edit().putString(K_CUSTOM_VIDEO_URL, trim(v)).apply(); }
    public String getCustomVideoKey() { return sp.getString(K_CUSTOM_VIDEO_KEY, ""); }
    public void setCustomVideoKey(String v) { sp.edit().putString(K_CUSTOM_VIDEO_KEY, trim(v)).apply(); }
    public String getCustomVideoModel() { return sp.getString(K_CUSTOM_VIDEO_MODEL, ""); }
    public void setCustomVideoModel(String v) { sp.edit().putString(K_CUSTOM_VIDEO_MODEL, trim(v)).apply(); }

    public boolean isNarrateSteps() { return sp.getBoolean("jarvis_narrate_steps", true); }
    public void setNarrateSteps(boolean v) { sp.edit().putBoolean("jarvis_narrate_steps", v).apply(); }
    public boolean isContinuousFollowUp() { return sp.getBoolean("jarvis_continuous_followup", false); }
    public void setContinuousFollowUp(boolean v) { sp.edit().putBoolean("jarvis_continuous_followup", v).apply(); }
    public int getAutoMinimizeSec() { return sp.getInt("jarvis_auto_min_sec", 6); }
    public void setAutoMinimizeSec(int v) { sp.edit().putInt("jarvis_auto_min_sec", Math.max(0, Math.min(60, v))).apply(); }
    public boolean isSmartRouterEnabled() { return sp.getBoolean("jarvis_smart_router", true); }
    public void setSmartRouterEnabled(boolean v) { sp.edit().putBoolean("jarvis_smart_router", v).apply(); }
    public boolean isBootAutoStart() { return sp.getBoolean("jarvis_boot_autostart", true); }
    public void setBootAutoStart(boolean v) { sp.edit().putBoolean("jarvis_boot_autostart", v).apply(); }

    public boolean isAutoTalkOnCall() { return sp.getBoolean("jarvis_auto_talk_on_call_v2", false); }
    public void setAutoTalkOnCall(boolean v) { sp.edit().putBoolean("jarvis_auto_talk_on_call_v2", v).apply(); }

    public boolean isAutoAnswerCalls() { return sp.getBoolean("jarvis_auto_answer_calls", false); }
    public void setAutoAnswerCalls(boolean v) { sp.edit().putBoolean("jarvis_auto_answer_calls", v).apply(); }

    public String getGeminiModel() {
        String m = sp.getString(K_GEMINI_MODEL, "gemini-2.5-flash");
        if (m == null || m.trim().isEmpty() || "gemini-3.8-flash".equals(m.trim()) || "gemini-3.5-flash-lite".equals(m.trim())) {
            return "gemini-2.5-flash";
        }
        return m.trim();
    }
    public void setGeminiModel(String v) {
        String m = trim(v);
        sp.edit().putString(K_GEMINI_MODEL, m.isEmpty() ? "gemini-2.5-flash" : m).apply();
    }

    public String getFetchedModelsJson() { return sp.getString(K_FETCHED_MODELS, "[]"); }
    public void setFetchedModelsJson(String v) { sp.edit().putString(K_FETCHED_MODELS, v == null ? "[]" : v).apply(); }

    public boolean isAutoTrendMode() { return sp.getBoolean(K_AUTO_TREND, true); }
    public void setAutoTrendMode(boolean v) { sp.edit().putBoolean(K_AUTO_TREND, v).apply(); }

    public String getTrendGeo() { return sp.getString(K_TREND_GEO, "IN"); }
    public void setTrendGeo(String v) { sp.edit().putString(K_TREND_GEO, trim(v).isEmpty() ? "IN" : trim(v)).apply(); }

    public String getSelectedSongName() { return sp.getString(K_SONG_NAME, ""); }
    public String getSelectedSongSource() { return sp.getString(K_SONG_SOURCE, ""); }
    public void setSelectedSong(String name, String source) {
        sp.edit().putString(K_SONG_NAME, trim(name)).putString(K_SONG_SOURCE, trim(source)).apply();
    }
    public void clearSelectedSong() {
        sp.edit().remove(K_SONG_NAME).remove(K_SONG_SOURCE).apply();
    }

    public String getLiveBundleUrl() { return sp.getString(K_LIVE_BUNDLE_URL, ""); }
    public void setLiveBundleUrl(String v) { sp.edit().putString(K_LIVE_BUNDLE_URL, trim(v)).apply(); }

    public String getSafTreeUri() { return sp.getString(K_SAF_TREE_URI, ""); }
    public void setSafTreeUri(String v) { sp.edit().putString(K_SAF_TREE_URI, trim(v)).apply(); }

    public String getBundleUpdatedAt() { return sp.getString(K_BUNDLE_UPDATED_AT, "Jarvis v3.0"); }
    public void setBundleUpdatedAt(String v) { sp.edit().putString(K_BUNDLE_UPDATED_AT, trim(v)).apply(); }

    public String getJarvisVoiceName() { return sp.getString("jarvis_voice_name", "Puck"); }
    public void setJarvisVoiceName(String v) {
        String s = trim(v);
        sp.edit().putString("jarvis_voice_name", s.isEmpty() ? "Puck" : s).apply();
    }

    public String getGeminiLiveModel() {
        String raw = sp.getString("gemini_live_model", "gemini-2.5-flash-native-audio-preview-12-2025");
        if (raw == null || raw.trim().isEmpty() || "gemini-3.8-live".equals(raw.trim())) {
            return "gemini-2.5-flash-native-audio-preview-12-2025";
        }
        return raw.trim();
    }
    public void setGeminiLiveModel(String v) {
        String s = trim(v);
        sp.edit().putString("gemini_live_model", s.isEmpty() ? "gemini-2.5-flash-native-audio-preview-12-2025" : s).apply();
    }

    // Jarvis God-Mode, Termux AntiGravity Loader & Call Settings
    public String getTermuxHttpUrl() { return sp.getString("jarvis_http_url", "http://127.0.0.1:8080"); }
    public void setTermuxHttpUrl(String v) {
        String s = trim(v);
        sp.edit().putString("jarvis_http_url", s.isEmpty() ? "http://127.0.0.1:8080" : s).apply();
    }

    public String getTermuxWsUrl() {
        String h = getTermuxHttpUrl();
        if (h.startsWith("https://")) return "wss://" + h.substring(8);
        if (h.startsWith("http://")) return "ws://" + h.substring(7);
        return h;
    }

    public boolean isWakeWordEnabled() { return sp.getBoolean("jarvis_wake_enabled", false); }
    public void setWakeWordEnabled(boolean v) { sp.edit().putBoolean("jarvis_wake_enabled", v).apply(); }

    public boolean isOrbAlwaysListening() { return sp.getBoolean("jarvis_orb_always_listen", true); }
    public void setOrbAlwaysListening(boolean v) { sp.edit().putBoolean("jarvis_orb_always_listen", v).apply(); }

    public int getSpeechRatePct() { return sp.getInt("jarvis_speech_rate", 103); } // Crisp conversational Hindi cadence
    public void setSpeechRatePct(int v) { sp.edit().putInt("jarvis_speech_rate", Math.max(60, Math.min(140, v))).apply(); }

    public boolean isVoiceMuted() { return sp.getBoolean("jarvis_voice_muted", false); }
    public void setVoiceMuted(boolean v) { sp.edit().putBoolean("jarvis_voice_muted", v).apply(); }

    public boolean isAntiGravityConnected() { return sp.getBoolean("agy_connected", false); }
    public void setAntiGravityConnected(boolean v) { sp.edit().putBoolean("agy_connected", v).apply(); }

    public boolean isAutoBankShieldEnabled() { return sp.getBoolean("jarvis_auto_bank_shield", true); }
    public void setAutoBankShieldEnabled(boolean v) { sp.edit().putBoolean("jarvis_auto_bank_shield", v).apply(); }

    public boolean isAutoRestoreAccOnBankExit() { return sp.getBoolean("jarvis_auto_restore_acc_bank_exit", true); }
    public void setAutoRestoreAccOnBankExit(boolean v) { sp.edit().putBoolean("jarvis_auto_restore_acc_bank_exit", v).apply(); }

    public boolean isBankShieldDisableAccessibility() { return sp.getBoolean("jarvis_bank_shield_disable_acc", true); }
    public void setBankShieldDisableAccessibility(boolean v) { sp.edit().putBoolean("jarvis_bank_shield_disable_acc", v).apply(); }

    public synchronized void saveExtractedProviderKey(String provider, String apiKey) {
        String p = trim(provider).toLowerCase(Locale.US);
        String k = trim(apiKey);
        if (p.isEmpty() || k.isEmpty()) return;
        try {
            JSONObject map = new JSONObject(sp.getString("jarvis_extracted_api_keys", "{}"));
            map.put(p, k);
            sp.edit().putString("jarvis_extracted_api_keys", map.toString()).apply();
        } catch (Exception ignored) {}
    }

    public String getExtractedProviderKeysJson() {
        return sp.getString("jarvis_extracted_api_keys", "{}");
    }

    public synchronized JSONArray getStandaloneMcpsArray() {
        try {
            String raw = sp.getString("jarvis_standalone_mcps_json", "[]");
            return new JSONArray((raw == null || raw.trim().isEmpty()) ? "[]" : raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public synchronized void saveStandaloneMcp(JSONObject item) {
        if (item == null) return;
        String id = trim(item.optString("id", ""));
        if (id.isEmpty()) return;
        JSONArray arr = getStandaloneMcpsArray();
        JSONArray next = new JSONArray();
        boolean replaced = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject cur = arr.optJSONObject(i);
            if (cur == null) continue;
            if (id.equals(cur.optString("id", ""))) {
                next.put(item);
                replaced = true;
            } else {
                next.put(cur);
            }
        }
        if (!replaced) next.put(item);
        sp.edit().putString("jarvis_standalone_mcps_json", next.toString()).apply();
    }

    public synchronized void removeStandaloneMcp(String id) {
        if (id == null || id.trim().isEmpty()) return;
        JSONArray arr = getStandaloneMcpsArray();
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject cur = arr.optJSONObject(i);
            if (cur != null && !id.equals(cur.optString("id", ""))) {
                next.put(cur);
            }
        }
        sp.edit().putString("jarvis_standalone_mcps_json", next.toString()).apply();
    }

    // === DEEP ETERNAL MEMORY (SQLITE + 1-YEAR+ ARCHIVE, EXTERNAL VAULT MIRROR & RELATIVE-DATE RECALL) ===
    private volatile boolean memDbMigrated = false;

    public JarvisMemoryDb getMemoryDb() {
        JarvisMemoryDb db = JarvisMemoryDb.getInstance(appCtx);
        if (!memDbMigrated) {
            memDbMigrated = true;
            db.migrateLegacyIfNeeded(this);
        }
        return db;
    }

    public synchronized JSONObject loadLegacyJsonDirect() {
        try {
            String raw = sp.getString("jarvis_persistent_memory_json", "");
            if (raw.isEmpty()) {
                raw = readUtf8FileSafe(new File(appCtx.getFilesDir(), "jarvis_eternal_memory.json"));
                if (raw.isEmpty()) raw = readUtf8FileSafe(getExternalVaultFile("jarvis_eternal_memory.json"));
                if (!raw.isEmpty()) sp.edit().putString("jarvis_persistent_memory_json", raw).apply();
            }
            if (!raw.isEmpty()) {
                JSONObject o = new JSONObject(raw);
                if (!o.has("facts")) o.put("facts", new JSONArray());
                if (!o.has("notes")) o.put("notes", new JSONObject());
                if (!o.has("preferences")) o.put("preferences", new JSONObject());
                return o;
            }
        } catch (Exception ignored) {}
        try {
            return new JSONObject().put("facts", new JSONArray()).put("notes", new JSONObject()).put("preferences", new JSONObject());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private File getInternalArchiveFile() {
        return new File(appCtx.getFilesDir(), "jarvis_eternal_archive.jsonl");
    }

    private File getExternalVaultFile(String fileName) {
        try {
            File ext = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "JarvisVault");
            if (!ext.exists()) ext.mkdirs();
            if (ext.exists() && ext.canWrite()) {
                return new File(ext, fileName);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String readUtf8FileSafe(File f) {
        if (f == null || !f.exists() || !f.canRead()) return "";
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(4 * 1024 * 1024, f.length())];
            int n = fis.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void writeUtf8FileSafe(File f, String content) {
        if (f == null || content == null) return;
        try {
            if (f.getParentFile() != null && !f.getParentFile().exists()) f.getParentFile().mkdirs();
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    public synchronized JSONObject loadPersistentMemoryObject() {
        JSONObject o = loadLegacyJsonDirect();
        try {
            JSONObject dbRes = getMemoryDb().searchAllJson("", 200);
            JSONArray dbFacts = dbRes.optJSONArray("facts");
            if (dbFacts != null && dbFacts.length() > 0) {
                o.put("facts", dbFacts);
            }
            o.put("stats", dbRes.optJSONObject("stats"));
            o.put("digests", dbRes.optJSONArray("digests"));
            o.put("turns", dbRes.optJSONArray("turns"));
        } catch (Exception ignored) {}
        return o;
    }

    public synchronized void savePersistentMemoryObject(JSONObject mem) {
        if (mem == null) return;
        String serialized = mem.toString();
        sp.edit().putString("jarvis_persistent_memory_json", serialized).apply();
        writeUtf8FileSafe(new File(appCtx.getFilesDir(), "jarvis_eternal_memory.json"), serialized);
        writeUtf8FileSafe(getExternalVaultFile("jarvis_eternal_memory.json"), serialized);
    }

    public synchronized JSONObject saveMemoryEntry(String category, String key, String value) {
        return saveMemoryEntry(category, key, value, false);
    }

    public synchronized JSONObject saveMemoryEntry(String category, String key, String value, boolean pinned) {
        JSONObject res = new JSONObject();
        try {
            String cat = (category == null || category.trim().isEmpty()) ? "facts" : category.trim().toLowerCase(Locale.US);
            String k = key == null ? "" : key.trim();
            String v = value == null ? "" : value.trim();
            if (v.isEmpty() && !k.isEmpty()) v = k;
            if (v.isEmpty()) return res.put("success", false).put("error", "याद रखने के लिए टेक्स्ट खाली है");

            String factTxt = "";
            boolean keepPinned = false;
            JSONObject mem = loadLegacyJsonDirect();
            String dateTag = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            if ("notes".equals(cat)) {
                String nk = k.isEmpty() ? ("note_" + System.currentTimeMillis()) : k;
                mem.optJSONObject("notes").put(nk, v);
                getMemoryDb().saveFact("notes", nk, v, true, "user_note");
            } else if ("preferences".equals(cat) || "pref".equals(cat)) {
                String pk = k.isEmpty() ? "preference" : k;
                mem.optJSONObject("preferences").put(pk, v);
                getMemoryDb().saveFact("preferences", pk, v, true, "user_pref");
            } else {
                factTxt = (!k.isEmpty() && !v.equals(k) && !v.toLowerCase(Locale.US).startsWith(k.toLowerCase(Locale.US) + ":"))
                        ? (k + ": " + v) : v;
                JSONArray facts = mem.optJSONArray("facts");
                if (facts == null) facts = new JSONArray();
                JSONArray next = new JSONArray();
                keepPinned = pinned || factTxt.toLowerCase(Locale.US).contains("hamesha")
                        || factTxt.toLowerCase(Locale.US).contains("always")
                        || factTxt.toLowerCase(Locale.US).contains("mera naam")
                        || factTxt.toLowerCase(Locale.US).contains("domain");
                getMemoryDb().saveFact(cat, k, factTxt, keepPinned, "chat");
                for (int i = 0; i < facts.length(); i++) {
                    JSONObject item = facts.optJSONObject(i);
                    String oldTxt = item != null ? item.optString("fact", "") : "";
                    if (!oldTxt.isEmpty() && !oldTxt.equalsIgnoreCase(factTxt)
                            && (k.isEmpty() || !oldTxt.toLowerCase(Locale.US).startsWith(k.toLowerCase(Locale.US) + ":"))) {
                        next.put(item);
                    }
                }
                next.put(new JSONObject().put("fact", factTxt).put("date", dateTag).put("ts", System.currentTimeMillis()).put("pinned", keepPinned));
                if (next.length() > 5000) {
                    int dropIdx = -1;
                    while (next.length() > 5000) {
                        dropIdx = -1;
                        for (int i = 0; i < next.length(); i++) {
                            JSONObject o = next.optJSONObject(i);
                            if (o == null || !o.optBoolean("pinned", false)) { dropIdx = i; break; }
                        }
                        if (dropIdx < 0) dropIdx = 0;
                        next.remove(dropIdx);
                    }
                }
                mem.put("facts", next);
            }
            savePersistentMemoryObject(mem);
            long cnt = getMemoryDb().getStatsJson().optLong("totalFacts", mem.optJSONArray("facts") != null ? mem.optJSONArray("facts").length() : 0);
            return res.put("success", true).put("totalFacts", cnt)
                    .put("message", "🧠 पक्का याद रख लिया (" + cnt + " memories): " + (v.length() > 120 ? v.substring(0, 120) + "..." : v));
        } catch (Exception e) {
            try { return res.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) { return res; }
        }
    }

    private static java.util.List<String> expandHinglishQueryTokens(String q) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        if (q == null || q.trim().isEmpty()) return new java.util.ArrayList<>();
        String low = q.toLowerCase(Locale.US);
        for (String t : low.split("[\\s,?!.।]+")) {
            if (t.length() >= 2) set.add(t);
        }
        String[][] groups = {
            {"naam", "name", "kaun", "kon", "identity", "mera"},
            {"site", "website", "domain", "url", "blog", "adsense", "blogger", "link"},
            {"kaam", "work", "project", "app", "banaya", "code"},
            {"pasand", "like", "favorite", "fav", "prefer", "style", "bhai"},
            {"gaana", "song", "music", "audio"},
            {"bank", "paytm", "upi", "gpay", "phonepe", "paise", "payment"},
            {"call", "phone", "number", "contact", "baat"},
            {"ads", "ad", "levelplay", "unity", "applovin", "itch"}
        };
        for (String[] grp : groups) {
            boolean hit = false;
            for (String w : grp) {
                if (low.contains(w)) { hit = true; break; }
            }
            if (hit) java.util.Collections.addAll(set, grp);
        }
        return new java.util.ArrayList<>(set);
    }

    public synchronized void autoExtractAndSaveFromTurn(String userText, String modelText) {
        try {
            String u = userText == null ? "" : userText.trim();
            if (u.length() < 10 || u.startsWith("__")) return;
            String low = u.toLowerCase(Locale.US).replaceAll("\\s+", " ").trim();
            if (low.contains("github_pat_") || low.contains("gsk_") || low.contains("aizasy") || low.contains("vck_")) return;
            // Skip pure noise greetings / single acknowledgements
            if (low.matches("^(hi|hii+|hello|hey|ok|okay|haan|han|hm+|accha|acha|thk|thik|theek|thik hai|theek hai|bye|thanks|thank you|shukriya|chalo)[!.?]*$")) {
                return;
            }
            // Capture ANY statement sharing personal facts, names, relationships, numbers, dates, tasks, places, links, or rules
            boolean isPureQuestion = (low.endsWith("?") || low.startsWith("kya ") || low.startsWith("kaise ") || low.startsWith("kab ") || low.startsWith("bata "))
                    && !low.contains("yaad rakh") && !low.contains("remember") && !low.contains("mera ");
            boolean important = !isPureQuestion && (
                    low.contains("mera") || low.contains("meri") || low.contains("mere")
                    || low.contains("my ") || low.contains("i am ") || low.contains("main ") || low.contains("hum ")
                    || low.contains("dost") || low.contains("friend") || low.contains("bhai") || low.contains("papa") || low.contains("mummy")
                    || low.contains("home") || low.contains("ghar") || low.contains("shop") || low.contains("address")
                    || low.contains("domain") || low.contains("website") || low.contains("site") || low.contains("app")
                    || low.contains("hamesha") || low.contains("always") || low.contains("kabhi mat") || low.contains("never ")
                    || low.contains("pasand") || low.contains("prefer") || low.contains("favorite")
                    || low.contains("yaad rakh") || low.contains("remember") || low.contains("bhoolna mat")
                    || low.contains("rule") || low.contains("niyam") || low.contains("kal ") || low.contains("parso") || low.contains("aaj ")
                    || low.matches(".*\\d{2,}.*") || u.length() >= 22);
            if (!important) return;
            String summary = u.length() > 320 ? u.substring(0, 320) : u;
            boolean pin = low.contains("yaad rakh") || low.contains("remember") || low.contains("hamesha")
                    || low.contains("mera naam") || low.contains("kabhi mat") || low.contains("rule") || low.contains("bhoolna mat");
            saveMemoryEntry("facts", "", summary, pin);
        } catch (Throwable ignored) {}
    }

    public synchronized JSONObject recallMemoryEntries(String query) {
        JSONObject res = new JSONObject();
        try {
            JSONObject dbRes = getMemoryDb().searchAllJson(query, 80);
            JSONArray rawFacts = dbRes.optJSONArray("facts");
            JSONArray matched = new JSONArray();
            if (rawFacts != null) {
                for (int i = 0; i < rawFacts.length(); i++) {
                    JSONObject o = rawFacts.optJSONObject(i);
                    if (o == null) continue;
                    String d = o.optString("date", "");
                    String f = o.optString("fact", "");
                    boolean pin = o.optBoolean("pinned", false);
                    matched.put((d.isEmpty() ? f : ("[" + d + "] " + f)) + (pin ? " ★" : ""));
                }
            }
            JSONArray archiveHits = new JSONArray();
            JSONArray dbTurns = dbRes.optJSONArray("turns");
            if (dbTurns != null) {
                for (int i = 0; i < Math.min(12, dbTurns.length()); i++) {
                    JSONObject to = dbTurns.optJSONObject(i);
                    if (to != null) archiveHits.put("[" + to.optString("date", "") + "] " + to.optString("summary", ""));
                }
            }
            JSONObject mem = loadLegacyJsonDirect();
            JSONObject stats = dbRes.optJSONObject("stats");
            return res.put("success", true)
                    .put("totalFacts", stats != null ? stats.optLong("totalFacts", matched.length()) : matched.length())
                    .put("totalTurns", stats != null ? stats.optLong("totalTurns", 0) : 0)
                    .put("totalDays", stats != null ? stats.optLong("totalDays", 0) : 0)
                    .put("facts", matched)
                    .put("rawFacts", rawFacts)
                    .put("archiveHits", archiveHits)
                    .put("digests", dbRes.optJSONArray("digests"))
                    .put("notes", mem.optJSONObject("notes"))
                    .put("preferences", mem.optJSONObject("preferences"));
        } catch (Exception e) {
            try { return res.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) { return res; }
        }
    }

    public synchronized JSONObject forgetMemoryEntry(String query) {
        JSONObject res = new JSONObject();
        try {
            String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
            if (q.isEmpty()) return res.put("success", false).put("error", "क्या हटाना है वह बताएँ");
            JSONObject mem = loadLegacyJsonDirect();
            int dbRemoved = getMemoryDb().deleteMatchingFacts(q);
            int removed = 0;
            JSONArray allFacts = mem.optJSONArray("facts");
            JSONArray nextFacts = new JSONArray();
            if (allFacts != null) {
                for (int i = 0; i < allFacts.length(); i++) {
                    JSONObject it = allFacts.optJSONObject(i);
                    String ft = it != null ? it.optString("fact", "") : "";
                    if (ft.toLowerCase(Locale.US).contains(q)) removed++;
                    else if (!ft.isEmpty()) nextFacts.put(it);
                }
            }
            mem.put("facts", nextFacts);
            JSONObject notes = mem.optJSONObject("notes");
            if (notes != null) {
                java.util.List<String> keysToRemove = new java.util.ArrayList<>();
                java.util.Iterator<String> it = notes.keys();
                while (it.hasNext()) {
                    String nk = it.next();
                    if (nk.toLowerCase(Locale.US).contains(q) || notes.optString(nk, "").toLowerCase(Locale.US).contains(q)) {
                        keysToRemove.add(nk);
                    }
                }
                for (String rk : keysToRemove) { notes.remove(rk); removed++; }
            }
            savePersistentMemoryObject(mem);
            int finalRemoved = Math.max(removed, dbRemoved);
            return res.put("success", true).put("removed", finalRemoved)
                    .put("message", finalRemoved > 0 ? ("🗑️ " + finalRemoved + " यादें मेमोरी से हटा दी गईं।") : "कोई मिलती-जुलती याद नहीं मिली।");
        } catch (Exception e) {
            try { return res.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) { return res; }
        }
    }

    private synchronized void appendEternalArchiveTurn(String userMsg, String modelMsg) {
        try {
            getMemoryDb().recordTurn(userMsg, modelMsg, "jarvis");
            String d = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
            String line = new JSONObject()
                    .put("date", d)
                    .put("ts", System.currentTimeMillis())
                    .put("u", userMsg.length() > 1600 ? userMsg.substring(0, 1600) : userMsg)
                    .put("m", modelMsg.length() > 2000 ? modelMsg.substring(0, 2000) : modelMsg)
                    .toString() + "\n";
            try (FileOutputStream fos = new FileOutputStream(getInternalArchiveFile(), true)) {
                fos.write(line.getBytes(StandardCharsets.UTF_8));
            }
            File extArch = getExternalVaultFile("jarvis_eternal_archive.jsonl");
            if (extArch != null) {
                try (FileOutputStream efos = new FileOutputStream(extArch, true)) {
                    efos.write(line.getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Throwable ignored) {}
    }

    public synchronized JSONArray searchEternalArchiveForQuery(String query, int maxHits) {
        JSONArray out = new JSONArray();
        try {
            File f = getInternalArchiveFile();
            if (!f.exists()) f = getExternalVaultFile("jarvis_eternal_archive.jsonl");
            if (f == null || !f.exists()) return out;

            String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
            java.util.List<String> tokens = expandHinglishQueryTokens(q);
            java.util.List<String> lines = new java.util.ArrayList<>();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String ln;
                while ((ln = br.readLine()) != null) {
                    if (!ln.trim().isEmpty()) lines.add(ln);
                }
            }
            java.util.List<String> matchedStr = new java.util.ArrayList<>();
            java.util.List<Integer> matchedScore = new java.util.ArrayList<>();
            int floor = Math.max(0, lines.size() - 8000);
            for (int i = lines.size() - 1; i >= floor; i--) {
                try {
                    JSONObject o = new JSONObject(lines.get(i));
                    String u = o.optString("u", "");
                    String m = o.optString("m", "");
                    String hay = (u + " " + m).toLowerCase(Locale.US);
                    int sc = 0;
                    if (q.isEmpty()) {
                        sc = 1;
                    } else {
                        if (hay.contains(q)) sc += 10;
                        for (String tk : tokens) {
                            if (tk.length() >= 2 && hay.contains(tk)) sc += 2;
                        }
                    }
                    if (sc > 0) {
                        String uShort = u.length() > 140 ? u.substring(0, 140) + "..." : u;
                        String mShort = m.length() > 180 ? m.substring(0, 180) + "..." : m;
                        matchedStr.add("[" + o.optString("date", "") + "] User: " + uShort + " => Jarvis: " + mShort);
                        matchedScore.add(sc);
                        if (q.isEmpty() && matchedStr.size() >= maxHits) break;
                    }
                } catch (Exception ignored) {}
            }
            if (!q.isEmpty() && !matchedStr.isEmpty()) {
                java.util.List<Integer> idxs = new java.util.ArrayList<>();
                for (int i = 0; i < matchedStr.size(); i++) idxs.add(i);
                java.util.Collections.sort(idxs, (a, b) -> Integer.compare(matchedScore.get(b), matchedScore.get(a)));
                for (int i = 0; i < Math.min(maxHits, idxs.size()); i++) out.put(matchedStr.get(idxs.get(i)));
            } else {
                for (int i = 0; i < Math.min(maxHits, matchedStr.size()); i++) out.put(matchedStr.get(i));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public synchronized void appendPersistentChatTurn(String userMsg, String modelMsg) {
        try {
            String u = userMsg == null ? "" : userMsg.trim();
            String m = modelMsg == null ? "" : modelMsg.trim();
            if (u.isEmpty() || m.isEmpty()) return;
            appendEternalArchiveTurn(u, m);
            autoExtractAndSaveFromTurn(u, m);
            if (u.length() > 1600) u = u.substring(0, 1600);
            if (m.length() > 2000) m = m.substring(0, 2000);
            JSONArray arr = getPersistentChatArray();
            arr.put(new JSONObject().put("role", "user").put("text", u).put("ts", System.currentTimeMillis()));
            arr.put(new JSONObject().put("role", "model").put("text", m).put("ts", System.currentTimeMillis()));
            while (arr.length() > 160) { // Keep 80 full user+model turns across restarts + archive for years!
                arr.remove(0);
            }
            sp.edit().putString("jarvis_persistent_chat_history_json", arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    public synchronized JSONArray getPersistentChatArray() {
        try {
            String raw = sp.getString("jarvis_persistent_chat_history_json", "[]");
            return new JSONArray((raw == null || raw.trim().isEmpty()) ? "[]" : raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public synchronized void clearPersistentChatHistory() {
        sp.edit().remove("jarvis_persistent_chat_history_json").apply();
    }

    public synchronized void mergeCoreMemoryFacts(JSONArray coreFacts, JSONObject coreNotes, JSONObject corePrefs) {
        try {
            JSONObject mem = loadPersistentMemoryObject();
            JSONArray localFacts = mem.optJSONArray("facts");
            if (localFacts == null) localFacts = new JSONArray();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < localFacts.length(); i++) {
                JSONObject o = localFacts.optJSONObject(i);
                if (o != null && !o.optString("fact", "").isEmpty()) seen.add(o.optString("fact", ""));
            }
            if (coreFacts != null) {
                for (int i = 0; i < coreFacts.length(); i++) {
                    JSONObject cf = coreFacts.optJSONObject(i);
                    String txt = cf != null ? cf.optString("fact", "") : coreFacts.optString(i, "");
                    if (txt != null && !txt.trim().isEmpty() && !seen.contains(txt.trim())) {
                        seen.add(txt.trim());
                        String tsDate = cf != null && cf.has("timestamp")
                                ? String.valueOf(cf.optString("timestamp", "")).replaceFirst("T.*", "")
                                : new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
                        localFacts.put(new JSONObject().put("fact", txt.trim()).put("date", tsDate).put("ts", System.currentTimeMillis()));
                    }
                }
            }
            while (localFacts.length() > 5000) localFacts.remove(0);
            mem.put("facts", localFacts);
            if (corePrefs != null) {
                JSONObject lp = mem.optJSONObject("preferences");
                java.util.Iterator<String> it = corePrefs.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (!lp.has(k)) lp.put(k, corePrefs.get(k));
                }
            }
            if (coreNotes != null) {
                JSONObject ln = mem.optJSONObject("notes");
                java.util.Iterator<String> it = coreNotes.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    Object val = coreNotes.get(k);
                    String strVal = (val instanceof JSONObject) ? ((JSONObject) val).optString("content", "") : String.valueOf(val);
                    if (!ln.has(k) && !strVal.isEmpty()) ln.put(k, strVal);
                }
            }
            savePersistentMemoryObject(mem);
        } catch (Exception ignored) {}
    }

    public String buildMemoryPromptBlock(int maxFacts, int maxRecentMessages) {
        return buildMemoryPromptBlockForQuery("", maxFacts, 12, 4, maxRecentMessages);
    }

    public String buildMemoryPromptBlockForQuery(String query, int maxRecentFacts, int maxMatchedFacts, int maxArchiveHits, int maxRecentMessages) {
        try {
            JSONObject mem = loadLegacyJsonDirect();
            return getMemoryDb().buildPromptContext(
                    query,
                    mem.optJSONObject("preferences"),
                    mem.optJSONObject("notes"),
                    getPersistentChatArray(),
                    Math.max(55, maxRecentFacts),
                    Math.max(30, maxMatchedFacts),
                    Math.max(40, maxRecentFacts),
                    Math.max(12, maxArchiveHits),
                    Math.max(20, maxRecentMessages)
            );
        } catch (Exception e) {
            return "";
        }
    }

    public boolean isBankSafePaused() { return sp.getBoolean("jarvis_bank_safe_paused", false); }
    public void setBankSafePaused(boolean v) { sp.edit().putBoolean("jarvis_bank_safe_paused", v).apply(); }

    public boolean isJarvisEnabled() { return sp.getBoolean("jarvis_power_enabled", true); }
    public void setJarvisEnabled(boolean v) { sp.edit().putBoolean("jarvis_power_enabled", v).apply(); }

    public String getWakePhraseMode() { return sp.getString("jarvis_wake_phrase_mode", "both"); }
    public void setWakePhraseMode(String mode) {
        String m = trim(mode).toLowerCase(Locale.US);
        if (!"gemini".equals(m) && !"jarvis".equals(m)) m = "both";
        sp.edit().putString("jarvis_wake_phrase_mode", m).apply();
    }

    public String getAgyModel() { return sp.getString("agy_model", "gemini-4-hydrogen-low"); }
    public void setAgyModel(String v) {
        String s = trim(v);
        sp.edit().putString("agy_model", s.isEmpty() ? "gemini-4-hydrogen-low" : s).apply();
    }

    public String getAgyEffort() { return sp.getString("agy_effort", "low"); }
    public void setAgyEffort(String v) {
        String s = trim(v);
        sp.edit().putString("agy_effort", s.isEmpty() ? "low" : s).apply();
    }

    public boolean isDirectAgyVoiceMode() { return sp.getBoolean("jarvis_direct_agy_voice", false); }
    public void setDirectAgyVoiceMode(boolean v) { sp.edit().putBoolean("jarvis_direct_agy_voice", v).apply(); }

    public boolean isAlwaysWatchScreen() { return sp.getBoolean("jarvis_always_watch_screen_v2", false); }
    public void setAlwaysWatchScreen(boolean v) { sp.edit().putBoolean("jarvis_always_watch_screen_v2", v).apply(); }

    public boolean isAutoSpeakAlerts() { return sp.getBoolean("jarvis_auto_speak_alerts", false); }
    public void setAutoSpeakAlerts(boolean v) { sp.edit().putBoolean("jarvis_auto_speak_alerts", v).apply(); }

    public boolean isKeepAccessibilityAutoOn() { return sp.getBoolean("jarvis_keep_acc_auto_on", true); }
    public void setKeepAccessibilityAutoOn(boolean v) { sp.edit().putBoolean("jarvis_keep_acc_auto_on", v).apply(); }

    // Natural Neural TTS (ElevenLabs / Edge Neural v2 / OpenAI / Gemini HD TTS), VoIP Webhook, Browser AdBlock & Daily Upload Date
    public String getTtsProvider() {
        String p = sp.getString("tts_provider", "auto_neural");
        if (p == null || p.trim().isEmpty() || "auto".equalsIgnoreCase(p.trim())) return "auto_neural";
        return p.trim();
    }
    public void setTtsProvider(String v) {
        String s = trim(v);
        sp.edit().putString("tts_provider", s.isEmpty() ? "auto_neural" : s).apply();
    }

    public String getElevenLabsKey() { return sp.getString("tts_elevenlabs_key", ""); }
    public void setElevenLabsKey(String v) { sp.edit().putString("tts_elevenlabs_key", trim(v)).apply(); }

    public String getElevenLabsVoiceId() {
        String v = sp.getString("tts_elevenlabs_voice", "K24eC7JpUgk8zMtQYrpV");
        if (v == null || v.trim().isEmpty() || "21m00Tcm4TlvDq8ikWAM".equals(v.trim())) {
            return "K24eC7JpUgk8zMtQYrpV"; // Viraj AI Narration Voice (Default)
        }
        return v.trim();
    }
    public void setElevenLabsVoiceId(String v) {
        String s = trim(v);
        sp.edit().putString("tts_elevenlabs_voice", s.isEmpty() ? "K24eC7JpUgk8zMtQYrpV" : s).apply();
    }

    public String getEffectiveEdgeVoice() {
        String v = getJarvisVoiceName();
        if (v != null && v.endsWith("Neural")) return v;
        String elId = getElevenLabsVoiceId();
        if ("7b9mYhmnp0y2qSH1FnBL".equals(elId)) return "hi-IN-MadhurNeural";
        if ("nwuvEDGFwpyogO4zlBHp".equals(elId)) return "hi-IN-SwaraNeural";
        return "en".equals(getLang()) ? "en-IN-PrabhatNeural" : "hi-IN-MadhurNeural";
    }

    public String getGeminiPrebuiltVoice() {
        String v = getJarvisVoiceName();
        if (v != null) {
            String low = v.trim().toLowerCase(Locale.US);
            if (low.contains("swara") || low.contains("neerja") || low.contains("kore")) return "Kore";
            if (low.contains("aoede")) return "Aoede";
            if (low.contains("fenrir")) return "Fenrir";
            if (low.contains("charon")) return "Charon";
        }
        return "Puck";
    }

    public String getOpenAiTtsKey() { return sp.getString("tts_openai_key", ""); }
    public void setOpenAiTtsKey(String v) { sp.edit().putString("tts_openai_key", trim(v)).apply(); }

    public String getOpenAiTtsVoice() { return sp.getString("tts_openai_voice", "nova"); }
    public void setOpenAiTtsVoice(String v) {
        String s = trim(v);
        sp.edit().putString("tts_openai_voice", s.isEmpty() ? "nova" : s).apply();
    }

    public String getVoipWebhookUrl() { return sp.getString("jarvis_voip_webhook", ""); }
    public void setVoipWebhookUrl(String v) { sp.edit().putString("jarvis_voip_webhook", trim(v)).apply(); }

    public String getGithubToken() { return sp.getString("jarvis_github_token", ""); }
    public void setGithubToken(String v) { sp.edit().putString("jarvis_github_token", trim(v)).apply(); }

    public String getVercelToken() { return sp.getString("jarvis_vercel_token", ""); }
    public void setVercelToken(String v) { sp.edit().putString("jarvis_vercel_token", trim(v)).apply(); }

    public String getGoogleCloudApiKey() { return sp.getString("jarvis_google_cloud_api_key", ""); }
    public void setGoogleCloudApiKey(String v) { sp.edit().putString("jarvis_google_cloud_api_key", trim(v)).apply(); }

    public String getLastAutoUploadDate() { return sp.getString("last_auto_upload_date", ""); }
    public void setLastAutoUploadDate(String v) { sp.edit().putString("last_auto_upload_date", trim(v)).apply(); }

    public boolean isAdBlockEnabled() { return sp.getBoolean("browser_adblock_enabled", true); }
    public void setAdBlockEnabled(boolean v) { sp.edit().putBoolean("browser_adblock_enabled", v).apply(); }

    public boolean isBackToOrbEnabled() { return sp.getBoolean("jarvis_back_to_orb", true); }
    public void setBackToOrbEnabled(boolean v) { sp.edit().putBoolean("jarvis_back_to_orb", v).apply(); }

    public boolean isAdsTestSuiteEnabled() { return sp.getBoolean("levelplay_test_suite_enabled", false); }
    public void setAdsTestSuiteEnabled(boolean v) { sp.edit().putBoolean("levelplay_test_suite_enabled", v).apply(); }

    public String getSponsorAdUrl() { return sp.getString("jarvis_sponsor_ad_url", ""); }
    public void setSponsorAdUrl(String v) { sp.edit().putString("jarvis_sponsor_ad_url", trim(v)).apply(); }

    public int getAdBonusCredits() { return Math.max(0, sp.getInt("levelplay_bonus_credits", 0)); }
    public void addAdBonusCredits(int delta) {
        sp.edit().putInt("levelplay_bonus_credits", Math.max(0, getAdBonusCredits() + delta)).apply();
    }
    public boolean consumeAdBonusCredit() {
        int c = getAdBonusCredits();
        if (c <= 0) return false;
        sp.edit().putInt("levelplay_bonus_credits", c - 1).apply();
        return true;
    }

    public void setPendingJarvisOsRelay(boolean pending) {
        sp.edit()
            .putBoolean("jarvisos_oauth_relay_pending", pending)
            .putLong("jarvisos_oauth_relay_ts", pending ? System.currentTimeMillis() : 0L)
            .apply();
    }

    public boolean isPendingJarvisOsRelayRecent() {
        if (!sp.getBoolean("jarvisos_oauth_relay_pending", false)) return false;
        long ts = sp.getLong("jarvisos_oauth_relay_ts", 0L);
        return ts > 0L && (System.currentTimeMillis() - ts) < 300_000L;
    }

    public synchronized void addLog(String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        String prev = sp.getString(K_LOGS, "");
        String next = "[" + ts + "] " + msg + (prev.isEmpty() ? "" : "\n" + prev);
        if (next.length() > 6000) {
            next = next.substring(0, 6000);
        }
        sp.edit().putString(K_LOGS, next).apply();
    }

    public String getLogs() { return sp.getString(K_LOGS, "JARVIS Engine ready."); }
    public void clearLogs() { sp.edit().putString(K_LOGS, "").apply(); }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
