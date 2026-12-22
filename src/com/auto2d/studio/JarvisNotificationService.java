package com.auto2d.studio;

import android.app.Notification;
import android.app.RemoteInput;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class JarvisNotificationService extends NotificationListenerService {

    private static volatile JarvisNotificationService instance;
    private final ConcurrentHashMap<String, StatusBarNotification> activeMap = new ConcurrentHashMap<>();

    public static JarvisNotificationService getInstance() { return instance; }
    public static boolean isServiceEnabled() { return instance != null; }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        refreshActiveMap();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        activeMap.clear();
        if (instance == this) instance = null;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || getPackageName().equals(sbn.getPackageName())) return;
        activeMap.put(sbn.getKey(), sbn);
        if (!JarvisForegroundService.isBridgeConnected()) return;
        JSONObject item = serializeSbn(sbn);
        if (item != null) JarvisForegroundService.pushNotificationToServer(item);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) activeMap.remove(sbn.getKey());
    }

    private void refreshActiveMap() {
        try {
            StatusBarNotification[] list = getActiveNotifications();
            if (list == null) return;
            for (StatusBarNotification sbn : list) {
                if (sbn != null && !getPackageName().equals(sbn.getPackageName())) {
                    activeMap.put(sbn.getKey(), sbn);
                }
            }
        } catch (Exception ignored) {}
    }

    public JSONArray listActiveNotifications(int limit) {
        JSONArray arr = new JSONArray();
        try {
            StatusBarNotification[] list = getActiveNotifications();
            if (list == null) return arr;
            int count = 0;
            for (StatusBarNotification sbn : list) {
                if (sbn != null && !getPackageName().equals(sbn.getPackageName())) {
                    activeMap.put(sbn.getKey(), sbn);
                }
                if (count >= limit) continue;
                JSONObject item = serializeSbn(sbn);
                if (item != null) {
                    arr.put(item);
                    count++;
                }
            }
        } catch (Exception ignored) {}
        return arr;
    }

    private static boolean hasRemoteReply(StatusBarNotification sbn) {
        Notification notif = sbn != null ? sbn.getNotification() : null;
        if (notif == null || notif.actions == null) return false;
        for (Notification.Action act : notif.actions) {
            if (act != null && act.actionIntent != null && act.getRemoteInputs() != null && act.getRemoteInputs().length > 0) {
                return true;
            }
        }
        return false;
    }

    private StatusBarNotification findMatchingSbn(String keyOrApp, boolean requireReply) {
        if (keyOrApp == null || keyOrApp.trim().isEmpty()) return null;
        String needle = keyOrApp.trim();
        StatusBarNotification exact = activeMap.get(needle);
        if (exact != null && (!requireReply || hasRemoteReply(exact))) return exact;
        String q = needle.toLowerCase(Locale.US);
        refreshActiveMap();
        StatusBarNotification fallback = null;
        for (Map.Entry<String, StatusBarNotification> ent : activeMap.entrySet()) {
            StatusBarNotification sbn = ent.getValue();
            if (sbn == null || sbn.getNotification() == null) continue;
            Bundle ex = sbn.getNotification().extras;
            String title = ex != null ? String.valueOf(ex.getCharSequence(Notification.EXTRA_TITLE, "")) : "";
            String text = ex != null ? String.valueOf(ex.getCharSequence(Notification.EXTRA_TEXT, "")) : "";
            String pkg = sbn.getPackageName() == null ? "" : sbn.getPackageName();
            String hay = (pkg + " " + title + " " + text).toLowerCase(Locale.US);
            if (!hay.contains(q)) continue;
            if (!requireReply) return sbn;
            if (hasRemoteReply(sbn)) return sbn;
            if (fallback == null) fallback = sbn;
        }
        return requireReply ? null : fallback;
    }

    /** Sends an inline RemoteInput reply directly to WhatsApp/SMS/Telegram notifications without opening the app. */
    public JSONObject replyToNotification(String keyOrApp, String replyText) {
        JSONObject out = new JSONObject();
        try {
            if (replyText == null || replyText.trim().isEmpty()) {
                return out.put("success", false).put("error", "Reply text is empty.");
            }
            StatusBarNotification sbn = findMatchingSbn(keyOrApp, true);
            if (sbn == null) {
                return out.put("success", false).put("error", "No reply-capable notification found for: " + keyOrApp);
            }
            Notification notif = sbn.getNotification();
            for (Notification.Action act : notif.actions) {
                if (act == null || act.actionIntent == null || act.getRemoteInputs() == null || act.getRemoteInputs().length == 0) {
                    continue;
                }
                RemoteInput[] inputs = act.getRemoteInputs();
                Intent fillIn = new Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
                Bundle bundle = new Bundle();
                bundle.putCharSequence(inputs[0].getResultKey(), replyText.trim());
                RemoteInput.addResultsToIntent(inputs, fillIn, bundle);
                act.actionIntent.send(this, 0, fillIn);
                return out.put("success", true).put("message", "💬 बैकग्राउंड में रिप्लाई भेज दिया: \"" + replyText.trim() + "\"");
            }
            return out.put("success", false).put("error", "Direct Quick-Reply unsupported by this notification.");
        } catch (Exception e) {
            try { out.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
            return out;
        }
    }

    public JSONObject dismissNotification(String keyOrApp) {
        JSONObject out = new JSONObject();
        try {
            StatusBarNotification sbn = findMatchingSbn(keyOrApp, false);
            if (sbn == null) {
                return out.put("success", false).put("error", "Notification not found: " + keyOrApp);
            }
            cancelNotification(sbn.getKey());
            activeMap.remove(sbn.getKey());
            return out.put("success", true).put("message", "🗑️ नोटिफ़िकेशन हटा दिया।");
        } catch (Exception e) {
            try { out.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
            return out;
        }
    }

    private JSONObject serializeSbn(StatusBarNotification sbn) {
        try {
            Notification notif = sbn.getNotification();
            if (notif == null) return null;
            Bundle extras = notif.extras;
            String title = extras != null ? String.valueOf(extras.getCharSequence(Notification.EXTRA_TITLE, "")) : "";
            String text = extras != null ? String.valueOf(extras.getCharSequence(Notification.EXTRA_TEXT, "")) : "";
            if (title.isEmpty() && text.isEmpty()) return null;

            boolean hasReply = false;
            if (notif.actions != null) {
                for (Notification.Action act : notif.actions) {
                    if (act != null && act.getRemoteInputs() != null && act.getRemoteInputs().length > 0) {
                        hasReply = true;
                        break;
                    }
                }
            }

            JSONObject obj = new JSONObject();
            obj.put("packageName", sbn.getPackageName());
            obj.put("title", title);
            obj.put("text", text);
            obj.put("postTime", sbn.getPostTime());
            obj.put("key", sbn.getKey());
            obj.put("hasReply", hasReply);
            return obj;
        } catch (Exception e) {
            return null;
        }
    }
}
