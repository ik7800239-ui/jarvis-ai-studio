package com.auto2d.studio;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class SocialUploader {

    public static class UploadOutcome {
        public boolean ok;
        public String message;
    }

    public static class CreatorApp {
        public final String icon;
        public final String name;
        public final String pkg;
        public final String role;
        public CreatorApp(String icon, String name, String pkg, String role) {
            this.icon = icon;
            this.name = name;
            this.pkg = pkg;
            this.role = role;
        }
    }

    public static final CreatorApp[] SOCIAL_APPS = {
        new CreatorApp("📘", "Facebook", "com.facebook.katana", "Reels / Page Share"),
        new CreatorApp("📸", "Instagram", "com.instagram.android", "Reels / Story"),
        new CreatorApp("▶", "YouTube", "com.google.android.youtube", "Shorts / Video"),
        new CreatorApp("🧵", "Threads", "com.instagram.barcelona", "Threads Video"),
        new CreatorApp("🎵", "TikTok", "com.zhiliaoapp.musically", "Short Video"),
        new CreatorApp("𝕏", "X (Twitter)", "com.twitter.android", "Video Post"),
        new CreatorApp("💼", "LinkedIn", "com.linkedin.android", "Creator Video"),
        new CreatorApp("👻", "Snapchat", "com.snapchat.android", "Spotlight"),
        new CreatorApp("🔥", "Moj", "in.mohalla.video", "Desi Shorts"),
        new CreatorApp("⚡", "Josh", "com.eterno.shortvideos", "Desi Reels"),
        new CreatorApp("💬", "ShareChat", "in.mohalla.sharechat", "Regional Feed")
    };

    public static final CreatorApp[] EDITOR_APPS = {
        new CreatorApp("✂️", "CapCut", "com.lemon.lvoverseas", "Pro Edit & Effects"),
        new CreatorApp("🎞️", "VN Editor", "com.frontrow.vlog", "Timeline & Color"),
        new CreatorApp("🎬", "InShot", "com.camerasideas.instashot", "Filters & Music"),
        new CreatorApp("🎥", "KineMaster", "com.nexstreaming.app.kinemasterfree", "Multi-Layer Edit"),
        new CreatorApp("🎨", "Canva", "com.canva.editor", "Thumbnail & Design")
    };

    public static boolean isAppInstalled(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static UploadOutcome uploadToYouTube(StudioPrefs prefs, File mp4, StoryScript script) {
        UploadOutcome out = new UploadOutcome();
        String token = prefs.getYtAccessToken();
        if (token.isEmpty()) token = OAuthManager.refreshYouTubeToken(prefs);
        if (token.isEmpty()) {
            out.ok = false;
            out.message = "YouTube कनेक्ट नहीं है।";
            return out;
        }

        try {
            JSONObject snippet = new JSONObject()
                .put("title", script.title.length() > 95 ? script.title.substring(0, 95) : script.title)
                .put("description", script.fullCaption())
                .put("tags", new JSONArray().put("Auto2D").put("Shorts").put("Animation"))
                .put("categoryId", "22");

            JSONObject status = new JSONObject()
                .put("privacyStatus", prefs.getYtPrivacy())
                .put("selfDeclaredMadeForKids", false);

            JSONObject meta = new JSONObject().put("snippet", snippet).put("status", status);

            Map<String, String> initHeaders = new HashMap<>();
            initHeaders.put("Authorization", "Bearer " + token);
            initHeaders.put("X-Upload-Content-Length", String.valueOf(mp4.length()));
            initHeaders.put("X-Upload-Content-Type", "video/mp4");

            String initUrl = "https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status";
            HttpJson.Resp init = HttpJson.postJson(initUrl, initHeaders, meta.toString(), 25000);

            if (!init.ok && init.code == 401) {
                String refreshed = OAuthManager.refreshYouTubeToken(prefs);
                if (!refreshed.isEmpty()) {
                    token = refreshed;
                    initHeaders.put("Authorization", "Bearer " + token);
                    init = HttpJson.postJson(initUrl, initHeaders, meta.toString(), 25000);
                }
            }

            if (!init.ok || init.locationHeader == null || init.locationHeader.isEmpty()) {
                out.ok = false;
                out.message = "YouTube अपलोड सत्र विफल: " + init.error;
                return out;
            }

            Map<String, String> putHeaders = new HashMap<>();
            putHeaders.put("Authorization", "Bearer " + token);
            HttpJson.Resp up = HttpJson.streamFile("PUT", init.locationHeader, putHeaders, "video/mp4", mp4, 180000);
            if (up.ok) {
                String vidId = new JSONObject(up.body).optString("id", "");
                out.ok = true;
                out.message = "YouTube पर बैकग्राउंड अपलोड सफल! https://youtu.be/" + vidId;
                prefs.addLog(out.message);
            } else {
                out.ok = false;
                out.message = "YouTube स्ट्रीम विफल: " + up.error;
                prefs.addLog(out.message);
            }
        } catch (Exception e) {
            out.ok = false;
            out.message = "YouTube त्रुटि: " + e.getMessage();
        }
        return out;
    }

    public static UploadOutcome uploadToInstagramReels(StudioPrefs prefs, File mp4, StoryScript script) {
        UploadOutcome out = new UploadOutcome();
        String token = prefs.getIgAccessToken();
        String igUserId = prefs.getIgUserId();
        if (token.isEmpty() || igUserId.isEmpty()) {
            out.ok = false;
            out.message = "Instagram Graph अकाउंट कनेक्ट नहीं है।";
            return out;
        }

        try {
            Map<String, String> form = new HashMap<>();
            form.put("upload_type", "resumable");
            form.put("media_type", "REELS");
            form.put("caption", script.fullCaption());
            form.put("access_token", token);

            HttpJson.Resp create = HttpJson.postForm(
                "https://graph.facebook.com/v21.0/" + igUserId + "/media", null, form, 25000
            );
            if (!create.ok) {
                out.ok = false;
                out.message = "IG कंटेनर विफल: " + create.error;
                return out;
            }
            JSONObject cJson = new JSONObject(create.body);
            String containerId = cJson.getString("id");
            String ruploadUri = cJson.optString("uri", "https://rupload.facebook.com/ig-api-upload/v21.0/" + containerId);

            Map<String, String> upHeaders = new HashMap<>();
            upHeaders.put("Authorization", "OAuth " + token);
            upHeaders.put("offset", "0");
            upHeaders.put("file_size", String.valueOf(mp4.length()));
            HttpJson.Resp up = HttpJson.streamFile("POST", ruploadUri, upHeaders, "application/octet-stream", mp4, 180000);
            if (!up.ok) {
                out.ok = false;
                out.message = "IG बाइनरी अपलोड विफल: " + up.error;
                return out;
            }

            for (int i = 0; i < 15; i++) {
                Thread.sleep(2500);
                HttpJson.Resp st = HttpJson.get(
                    "https://graph.facebook.com/v21.0/" + containerId + "?fields=status_code,status&access_token=" + token,
                    null, 15000
                );
                if (st.ok) {
                    String statusCode = new JSONObject(st.body).optString("status_code", "");
                    if ("FINISHED".equalsIgnoreCase(statusCode)) break;
                    if ("ERROR".equalsIgnoreCase(statusCode) || "EXPIRED".equalsIgnoreCase(statusCode)) {
                        out.ok = false;
                        out.message = "IG प्रोसेसिंग त्रुटि: " + st.body;
                        return out;
                    }
                }
            }

            Map<String, String> pubForm = new HashMap<>();
            pubForm.put("creation_id", containerId);
            pubForm.put("access_token", token);
            HttpJson.Resp pub = HttpJson.postForm(
                "https://graph.facebook.com/v21.0/" + igUserId + "/media_publish", null, pubForm, 25000
            );
            if (pub.ok) {
                String postId = new JSONObject(pub.body).optString("id", "");
                out.ok = true;
                out.message = "Instagram Reel पब्लिश! ID: " + postId;
                prefs.addLog(out.message);
            } else {
                out.ok = false;
                out.message = "IG पब्लिश विफल: " + pub.error;
                prefs.addLog(out.message);
            }
        } catch (Exception e) {
            out.ok = false;
            out.message = "Instagram त्रुटि: " + e.getMessage();
        }
        return out;
    }

    /**
     * Publishes local MP4 directly to a Facebook Page as a Reel via Meta's 3-step video_reels Graph API.
     */
    public static UploadOutcome uploadToFacebookReels(StudioPrefs prefs, File mp4, StoryScript script) {
        UploadOutcome out = new UploadOutcome();
        String pageId = prefs.getFbPageId();
        String pageToken = prefs.getFbPageToken();
        if (pageId.isEmpty() || pageToken.isEmpty()) {
            out.ok = false;
            out.message = "Facebook Page कनेक्ट नहीं है।";
            return out;
        }

        try {
            // Step 1: upload_phase=start
            Map<String, String> startForm = new HashMap<>();
            startForm.put("upload_phase", "start");
            startForm.put("access_token", pageToken);
            HttpJson.Resp startRes = HttpJson.postForm(
                "https://graph.facebook.com/v21.0/" + pageId + "/video_reels", null, startForm, 25000
            );
            if (!startRes.ok) {
                out.ok = false;
                out.message = "FB Reel स्टार्ट विफल: " + startRes.error;
                return out;
            }
            JSONObject sObj = new JSONObject(startRes.body);
            String videoId = sObj.getString("video_id");
            String uploadUrl = sObj.optString("upload_url", "https://rupload.facebook.com/video-upload/v21.0/" + videoId);

            // Step 2: Binary stream to rupload.facebook.com
            Map<String, String> upHeaders = new HashMap<>();
            upHeaders.put("Authorization", "OAuth " + pageToken);
            upHeaders.put("offset", "0");
            upHeaders.put("file_size", String.valueOf(mp4.length()));
            HttpJson.Resp up = HttpJson.streamFile("POST", uploadUrl, upHeaders, "application/octet-stream", mp4, 180000);
            if (!up.ok) {
                out.ok = false;
                out.message = "FB बाइनरी अपलोड विफल: " + up.error;
                return out;
            }

            // Step 3: upload_phase=finish + PUBLISHED
            Map<String, String> finForm = new HashMap<>();
            finForm.put("upload_phase", "finish");
            finForm.put("video_id", videoId);
            finForm.put("video_state", "PUBLISHED");
            finForm.put("description", script.fullCaption());
            finForm.put("share_to_feed", "true");
            finForm.put("access_token", pageToken);

            HttpJson.Resp finRes = HttpJson.postForm(
                "https://graph.facebook.com/v21.0/" + pageId + "/video_reels", null, finForm, 25000
            );
            if (finRes.ok) {
                out.ok = true;
                out.message = "Facebook Reel पब्लिश! ID: " + videoId;
                prefs.addLog(out.message);
            } else {
                out.ok = false;
                out.message = "FB Reel फ़िनिश विफल: " + finRes.error;
                prefs.addLog(out.message);
            }
        } catch (Exception e) {
            out.ok = false;
            out.message = "Facebook त्रुटि: " + e.getMessage();
        }
        return out;
    }

    /**
     * Triggers an optional universal webhook (Zapier / n8n / Make / TryPost) for TikTok, X, LinkedIn, etc.
     */
    public static UploadOutcome triggerCreatorWebhook(StudioPrefs prefs, File mp4, StoryScript script) {
        UploadOutcome out = new UploadOutcome();
        String url = prefs.getWebhookUrl();
        if (url.isEmpty()) {
            out.ok = false;
            out.message = "Webhook URL सेट नहीं है।";
            return out;
        }
        try {
            JSONObject payload = new JSONObject()
                .put("title", script.title)
                .put("caption", script.fullCaption())
                .put("filename", mp4.getName())
                .put("sizeBytes", mp4.length())
                .put("durationSec", script.durationSec)
                .put("theme", StoryScript.THEME_NAMES[script.theme]);

            Map<String, String> headers = new HashMap<>();
            if (!prefs.getWebhookToken().isEmpty()) {
                headers.put("Authorization", "Bearer " + prefs.getWebhookToken());
            }
            HttpJson.Resp r = HttpJson.postJson(url, headers, payload.toString(), 20000);
            out.ok = r.ok;
            out.message = r.ok ? "Creator Webhook ट्रिगर सफल!" : ("Webhook त्रुटि: " + r.error);
            prefs.addLog(out.message);
        } catch (Exception e) {
            out.ok = false;
            out.message = "Webhook त्रुटि: " + e.getMessage();
        }
        return out;
    }

    public static void shareToApp(Context ctx, File file, String targetPackage, String caption) {
        Uri uri = MediaContentProvider.uriForVaultFile(file.getName());
        String mime = file.getName().endsWith(".png") ? "image/png" : "video/mp4";
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType(mime);
        share.putExtra(Intent.EXTRA_STREAM, uri);
        if (caption != null && !caption.isEmpty()) {
            share.putExtra(Intent.EXTRA_TEXT, caption);
        }
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (targetPackage != null && !targetPackage.isEmpty()) {
            share.setPackage(targetPackage);
        }
        try {
            ctx.startActivity(share);
        } catch (Exception e) {
            Intent chooser = Intent.createChooser(new Intent(share).setPackage(null), "ऐप में भेजें / शेयर करें");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(chooser);
        }
    }
}
