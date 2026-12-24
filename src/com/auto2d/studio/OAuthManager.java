package com.auto2d.studio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;

/**
 * Handles serverless OAuth 2.0 PKCE for YouTube and Meta Graph OAuth (Instagram + Facebook Pages).
 */
public class OAuthManager {

    public static final String YT_REDIRECT_URI = "com.example.jarvis:/oauth2redirect";
    public static final String IG_REDIRECT_URI = "com.example.jarvis://ig_callback";
    public static final String ACTION_AUTH_UPDATED = "com.example.jarvis.AUTH_UPDATED";

    public static boolean launchYouTubeOAuth(Context ctx, StudioPrefs prefs) {
        String clientId = prefs.getYtClientId();
        if (clientId.isEmpty()) return false;

        try {
            byte[] raw = new byte[32];
            new SecureRandom().nextBytes(raw);
            String verifier = Base64.encodeToString(raw, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            prefs.setYtPkceVerifier(verifier);

            byte[] sha = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            String challenge = Base64.encodeToString(sha, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);

            String url = "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + enc(clientId)
                + "&redirect_uri=" + enc(YT_REDIRECT_URI)
                + "&response_type=code"
                + "&scope=" + enc("https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly")
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256"
                + "&state=yt_only"
                + "&access_type=offline"
                + "&prompt=consent";

            openInAppCustomTab(ctx, url);
            prefs.addLog("YouTube OAuth लॉगिन पेज खोला गया।");
            return true;
        } catch (Exception e) {
            prefs.addLog("YouTube OAuth लॉन्च त्रुटि: " + e.getMessage());
            return false;
        }
    }

    public static boolean launchGoogleWorkspaceOAuth(Context ctx, StudioPrefs prefs) {
        String clientId = prefs.getYtClientId();
        if (clientId.isEmpty()) clientId = StudioPrefs.DEFAULT_YT_CLIENT_ID;
        try {
            byte[] raw = new byte[32];
            new SecureRandom().nextBytes(raw);
            String verifier = Base64.encodeToString(raw, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            prefs.setYtPkceVerifier(verifier);

            byte[] sha = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            String challenge = Base64.encodeToString(sha, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);

            String scopes = "https://www.googleapis.com/auth/userinfo.email "
                + "https://www.googleapis.com/auth/userinfo.profile "
                + "https://www.googleapis.com/auth/drive.readonly "
                + "https://www.googleapis.com/auth/gmail.readonly "
                + "https://www.googleapis.com/auth/gmail.send "
                + "https://www.googleapis.com/auth/calendar "
                + "https://www.googleapis.com/auth/youtube.upload "
                + "https://www.googleapis.com/auth/youtube.readonly "
                + "https://www.googleapis.com/auth/webmasters "
                + "https://www.googleapis.com/auth/analytics.readonly";

            String url = "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + enc(clientId)
                + "&redirect_uri=" + enc(YT_REDIRECT_URI)
                + "&response_type=code"
                + "&scope=" + enc(scopes)
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256"
                + "&state=google_suite"
                + "&access_type=offline"
                + "&prompt=consent";

            openInAppCustomTab(ctx, url);
            prefs.addLog("Google Workspace OAuth लॉगिन शीट खोली गई।");
            return true;
        } catch (Exception e) {
            prefs.addLog("Google OAuth लॉन्च त्रुटि: " + e.getMessage());
            return false;
        }
    }

    public static boolean launchMetaOAuth(Context ctx, StudioPrefs prefs) {
        String appId = prefs.getIgAppId();
        if (appId.isEmpty()) return false;

        try {
            String scopes = "instagram_basic,instagram_content_publish,pages_show_list,pages_read_engagement,pages_manage_posts";
            String url = "https://www.facebook.com/v21.0/dialog/oauth"
                + "?client_id=" + enc(appId)
                + "&redirect_uri=" + enc(IG_REDIRECT_URI)
                + "&response_type=code"
                + "&scope=" + enc(scopes);

            Intent intent = new Intent(ctx, InAppAuthActivity.class);
            intent.putExtra(InAppAuthActivity.EXTRA_URL, url);
            intent.putExtra(InAppAuthActivity.EXTRA_TITLE, "Instagram & Facebook Sign-In");
            if (!(ctx instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            prefs.addLog("Meta (Facebook & Instagram) In-App Sign-In खोला गया।");
            return true;
        } catch (Exception e) {
            prefs.addLog("Meta OAuth लॉन्च त्रुटि: " + e.getMessage());
            return false;
        }
    }

    public static String handleYouTubeCode(Context ctx, StudioPrefs prefs, String code) {
        String clientId = prefs.getYtClientId();
        String verifier = prefs.getYtPkceVerifier();
        if (clientId.isEmpty() || verifier.isEmpty()) {
            return "YouTube Client ID या PKCE verifier गायब है।";
        }

        Map<String, String> form = new HashMap<>();
        form.put("client_id", clientId);
        form.put("code", code);
        form.put("code_verifier", verifier);
        form.put("grant_type", "authorization_code");
        form.put("redirect_uri", YT_REDIRECT_URI);

        HttpJson.Resp resp = HttpJson.postForm("https://oauth2.googleapis.com/token", null, form, 20000);
        if (!resp.ok) {
            return "YouTube टोकन त्रुटि: " + resp.error;
        }

        try {
            JSONObject obj = new JSONObject(resp.body);
            String access = obj.getString("access_token");
            String refresh = obj.optString("refresh_token", "");
            String chName = fetchYouTubeChannelName(access);
            prefs.saveYtAuth(access, refresh, chName);
            syncGoogleAuthToCore(prefs, clientId, access, refresh, "", chName, "youtube.upload youtube.readonly");
            prefs.addLog("YouTube कनेक्ट हो गया: " + chName);
            notifyAuthChanged(ctx);
            return "OK:" + chName;
        } catch (Exception e) {
            return "YouTube JSON पार्स त्रुटि: " + e.getMessage();
        }
    }

    public static String handleGoogleWorkspaceCode(Context ctx, StudioPrefs prefs, String code) {
        String clientId = prefs.getYtClientId();
        if (clientId.isEmpty()) clientId = StudioPrefs.DEFAULT_YT_CLIENT_ID;
        String verifier = prefs.getYtPkceVerifier();
        if (verifier.isEmpty()) {
            return "Google PKCE verifier गायब है — फिर से Connect दबाएँ।";
        }
        Map<String, String> form = new HashMap<>();
        form.put("client_id", clientId);
        form.put("code", code);
        form.put("code_verifier", verifier);
        form.put("grant_type", "authorization_code");
        form.put("redirect_uri", YT_REDIRECT_URI);

        HttpJson.Resp resp = HttpJson.postForm("https://oauth2.googleapis.com/token", null, form, 20000);
        if (!resp.ok) {
            return "Google टोकन त्रुटि: " + resp.error;
        }
        try {
            JSONObject obj = new JSONObject(resp.body);
            String access = obj.getString("access_token");
            String refresh = obj.optString("refresh_token", "");
            String scope = obj.optString("scope", "");

            String email = "";
            String name = "";
            try {
                Map<String, String> h = new HashMap<>();
                h.put("Authorization", "Bearer " + access);
                HttpJson.Resp ur = HttpJson.get("https://www.googleapis.com/oauth2/v2/userinfo", h, 10000);
                if (ur.ok && ur.body != null) {
                    JSONObject uj = new JSONObject(ur.body);
                    email = uj.optString("email", "");
                    name = uj.optString("name", "");
                }
            } catch (Exception ignored) {}

            prefs.saveGoogleWorkspaceAuth(access, refresh, email, name);
            if (scope.contains("youtube")) {
                String chName = fetchYouTubeChannelName(access);
                prefs.saveYtAuth(access, refresh, chName);
            }
            syncGoogleAuthToCore(prefs, clientId, access, refresh, email, name, scope);
            prefs.addLog("Google Workspace कनेक्ट हो गया: " + (email.isEmpty() ? "Google Account" : email));
            notifyAuthChanged(ctx);
            return "OK:Google (" + (email.isEmpty() ? "Connected" : email) + ")";
        } catch (Exception e) {
            return "Google JSON पार्स त्रुटि: " + e.getMessage();
        }
    }

    public static void syncGoogleAuthToCore(StudioPrefs prefs, String clientId, String access, String refresh, String email, String name, String scope) {
        try {
            JSONObject payload = new JSONObject()
                .put("clientId", clientId)
                .put("accessToken", access)
                .put("refreshToken", refresh)
                .put("email", email)
                .put("name", name)
                .put("channelName", prefs.getYtChannelName())
                .put("scope", scope);
            String body = payload.toString();
            String primary = prefs.getTermuxHttpUrl().replaceAll("/+$", "");
            HttpJson.postJson(primary + "/api/integrations/google", null, body, 5000);
            for (String b : new String[]{"http://127.0.0.1:18765", "http://127.0.0.1:18766", "http://127.0.0.1:8765", "http://127.0.0.1:8766"}) {
                if (!b.equals(primary)) {
                    try { HttpJson.postJson(b + "/api/integrations/google", null, body, 2500); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
    }

    public static String refreshYouTubeToken(StudioPrefs prefs) {
        String refresh = prefs.getYtRefreshToken();
        String clientId = prefs.getYtClientId();
        if (refresh.isEmpty() || clientId.isEmpty()) return "";

        Map<String, String> form = new HashMap<>();
        form.put("client_id", clientId);
        form.put("refresh_token", refresh);
        form.put("grant_type", "refresh_token");

        HttpJson.Resp resp = HttpJson.postForm("https://oauth2.googleapis.com/token", null, form, 20000);
        if (resp.ok) {
            try {
                JSONObject obj = new JSONObject(resp.body);
                String access = obj.optString("access_token", "");
                if (!access.isEmpty()) {
                    prefs.saveYtAuth(access, null, null);
                    return access;
                }
            } catch (Exception ignored) {}
        }
        return "";
    }

    public static String fetchYouTubeChannelName(String accessToken) {
        try {
            Map<String, String> h = new HashMap<>();
            h.put("Authorization", "Bearer " + accessToken);
            HttpJson.Resp r = HttpJson.get("https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true", h, 15000);
            if (r.ok) {
                JSONObject j = new JSONObject(r.body);
                JSONArray items = j.optJSONArray("items");
                if (items != null && items.length() > 0) {
                    return items.getJSONObject(0).getJSONObject("snippet").optString("title", "YouTube Channel");
                }
            }
        } catch (Exception ignored) {}
        return "YouTube Connected";
    }

    public static String handleInstagramCode(Context ctx, StudioPrefs prefs, String code) {
        try {
            String token = "";
            String bridge = prefs.getIgBridgeUrl();
            if (!bridge.isEmpty()) {
                JSONObject payload = new JSONObject()
                    .put("code", code)
                    .put("redirect_uri", IG_REDIRECT_URI);
                HttpJson.Resp br = HttpJson.postJson(bridge, null, payload.toString(), 20000);
                if (br.ok) {
                    token = new JSONObject(br.body).optString("access_token", "");
                }
            } else if (!prefs.getIgAppId().isEmpty() && !prefs.getIgAppSecret().isEmpty()) {
                String url = "https://graph.facebook.com/v21.0/oauth/access_token"
                    + "?client_id=" + enc(prefs.getIgAppId())
                    + "&redirect_uri=" + enc(IG_REDIRECT_URI)
                    + "&client_secret=" + enc(prefs.getIgAppSecret())
                    + "&code=" + enc(code);
                HttpJson.Resp r = HttpJson.get(url, null, 20000);
                if (r.ok) {
                    token = new JSONObject(r.body).optString("access_token", "");
                }
            } else {
                return "Meta OAuth code मिला, लेकिन Token एक्सचेंज के लिए Settings में App Secret या Bridge URL डालें (या सीधे Graph Token पेस्ट करें)।";
            }

            if (token.isEmpty()) return "Meta टोकन प्राप्त नहीं हो सका।";
            return verifyAndSaveMetaToken(ctx, prefs, token);
        } catch (Exception e) {
            return "Meta OAuth त्रुटि: " + e.getMessage();
        }
    }

    /**
     * Discovers BOTH Facebook Page (id, name, page access token) AND linked Instagram Business Account!
     */
    public static String verifyAndSaveMetaToken(Context ctx, StudioPrefs prefs, String accessToken) {
        try {
            HttpJson.Resp pages = HttpJson.get(
                "https://graph.facebook.com/v21.0/me/accounts?fields=id,name,access_token,instagram_business_account{id,username}&access_token=" + enc(accessToken),
                null, 20000
            );
            if (!pages.ok) return "Meta टोकन वेरिफ़ाई त्रुटि: " + pages.error;

            JSONArray arr = new JSONObject(pages.body).optJSONArray("data");
            boolean fbDone = false;
            boolean igDone = false;
            StringBuilder connected = new StringBuilder();

            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject pg = arr.getJSONObject(i);
                    String pageId = pg.optString("id", "");
                    String pageName = pg.optString("name", "Facebook Page");
                    String pageToken = pg.optString("access_token", accessToken);
                    if (!fbDone && !pageId.isEmpty()) {
                        prefs.saveFbAuth(pageId, pageName, pageToken);
                        fbDone = true;
                        connected.append("FB: ").append(pageName);
                        prefs.addLog("Facebook Page कनेक्ट हो गया: " + pageName);
                    }
                    JSONObject ig = pg.optJSONObject("instagram_business_account");
                    if (!igDone && ig != null && !ig.optString("id").isEmpty()) {
                        String igId = ig.getString("id");
                        String uname = ig.optString("username", "Instagram");
                        prefs.saveIgAuth(accessToken, igId, "@" + uname);
                        igDone = true;
                        if (connected.length() > 0) connected.append(" | ");
                        connected.append("IG: @").append(uname);
                        prefs.addLog("Instagram कनेक्ट हो गया: @" + uname);
                    }
                }
            }

            if (!fbDone && !igDone) {
                return "टोकन मान्य है, पर कोई Facebook Page या Instagram Business अकाउंट नहीं मिला।";
            }
            notifyAuthChanged(ctx);
            return "OK:" + connected;
        } catch (Exception e) {
            return "Meta वेरिफ़ाई त्रुटि: " + e.getMessage();
        }
    }

    private static void openInAppCustomTab(Context ctx, String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        Bundle extras = new Bundle();
        if (Build.VERSION.SDK_INT >= 18) {
            extras.putBinder("android.support.customtabs.extra.SESSION", null);
        }
        extras.putInt("android.support.customtabs.extra.TOOLBAR_COLOR", Color.parseColor("#0F172A"));
        intent.putExtras(extras);
        if (!(ctx instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(intent);
    }

    public static void notifyAuthChanged(Context ctx) {
        ctx.sendBroadcast(new Intent(ACTION_AUTH_UPDATED).setPackage(ctx.getPackageName()));
        try {
            Intent osSync = new Intent("com.israil.jarvisos.ACTION_JARVIS_AI_OAUTH_SYNC");
            osSync.setPackage("com.israil.jarvisos");
            ctx.sendBroadcast(osSync);
        } catch (Exception ignored) {}
    }

    private static String enc(String v) {
        try {
            return URLEncoder.encode(v, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
