package com.auto2d.studio;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.CallLog;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.provider.Telephony;
import android.view.KeyEvent;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.Arrays;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unified Android System Settings & Device Toggle Controller for Jarvis.
 * Combines direct Android APIs (AudioManager, NotificationManager DND, CameraManager Torch,
 * Settings.System WRITE_SETTINGS) with Android 10+ Settings Panels and Samsung/Stock Quick Settings
 * Accessibility automation so Jarvis can adjust settings without refusing.
 */
public class JarvisSystemController {

    public static boolean canWriteSettings(Context ctx) {
        try {
            return Settings.System.canWrite(ctx);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean hasDndAccess(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            return nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Exception e) {
            return false;
        }
    }

    public static void openWriteSettingsPermission(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    public static void openDndSettingsPermission(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    public static JSONObject executeSetting(Context ctx, String rawSetting, String rawValue, int amount) {
        try {
            String key = rawSetting == null ? "" : rawSetting.trim().toLowerCase(Locale.US);
            String val = rawValue == null ? "" : rawValue.trim().toLowerCase(Locale.US);

            if (key.contains("torch") || key.contains("flash")) {
                return setFlashlight(ctx, parseDesiredState(val, null));
            }

            if (key.contains("media")) {
                return dispatchMediaControl(ctx, val);
            }

            if (key.equals("alarm") || key.equals("timer")) {
                JSONObject p = new JSONObject().put("mode", key);
                if (amount > 0) p.put("seconds", amount);
                if (!val.isEmpty() && !val.equals("show")) {
                    if ("timer".equals(key)) p.put("seconds", extractInt(val, amount > 0 ? amount : 60));
                    else p.put("mode", val);
                }
                return handleAlarmOrTimer(ctx, p);
            }

            if (key.contains("notif")) {
                return readNotifications(ctx, val, amount > 0 ? amount : 10, false);
            }

            if (key.contains("volume") || key.contains("sound") || key.equals("mute") || key.equals("unmute")) {
                int stream = AudioManager.STREAM_MUSIC;
                if (key.contains("ring")) stream = AudioManager.STREAM_RING;
                else if (key.contains("alarm")) stream = AudioManager.STREAM_ALARM;
                else if (key.contains("call") || key.contains("voice")) stream = AudioManager.STREAM_VOICE_CALL;
                else if (key.contains("notif")) stream = AudioManager.STREAM_NOTIFICATION;
                if (key.equals("mute")) val = "mute";
                else if (key.equals("unmute")) val = "65";
                return adjustVolume(ctx, stream, val, amount);
            }

            if (key.equals("silent") || key.equals("vibrate") || key.equals("ring") || key.equals("ringer") || key.equals("sound_mode")) {
                String mode = (key.equals("silent") || key.equals("vibrate") || key.equals("ring")) && val.isEmpty() ? key : val;
                return setRingerMode(ctx, mode);
            }

            if (key.contains("dnd") || key.contains("disturb")) {
                return setDndMode(ctx, parseDesiredState(val, true));
            }

            if (key.contains("bright")) {
                return setBrightness(ctx, val, amount);
            }

            if (key.contains("timeout")) {
                int sec = amount > 0 ? amount : extractInt(val, 60);
                return setScreenTimeout(ctx, sec);
            }

            if (key.contains("rotate")) {
                return setAutoRotate(ctx, parseDesiredState(val, null));
            }

            if (key.contains("wifi") || key.contains("wi-fi")) {
                return toggleQuickTileOrPanel(ctx, "Wi-Fi",
                        new String[]{"wi-fi", "wifi", "वाई-फ़ाई", "wlan"},
                        parseDesiredState(val, null),
                        Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : Settings.ACTION_WIRELESS_SETTINGS);
            }

            if (key.contains("bluetooth") || key.equals("bt")) {
                return toggleQuickTileOrPanel(ctx, "Bluetooth",
                        new String[]{"bluetooth", "ब्लूटूथ"},
                        parseDesiredState(val, null),
                        Settings.ACTION_BLUETOOTH_SETTINGS);
            }

            if (key.contains("data") || key.contains("internet")) {
                return toggleQuickTileOrPanel(ctx, "Mobile Data",
                        new String[]{"mobile data", "cellular data", "मोबाइल डेटा", "data"},
                        parseDesiredState(val, null),
                        Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : Settings.ACTION_WIRELESS_SETTINGS);
            }

            if (key.contains("hotspot")) {
                return toggleQuickTileOrPanel(ctx, "Mobile Hotspot",
                        new String[]{"mobile hotspot", "hotspot", "हॉटस्पॉट", "portable hotspot"},
                        parseDesiredState(val, null),
                        Settings.ACTION_WIRELESS_SETTINGS);
            }

            if (key.contains("location") || key.contains("gps")) {
                return toggleQuickTileOrPanel(ctx, "Location",
                        new String[]{"location", "gps", "लोकेशन"},
                        parseDesiredState(val, null),
                        Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            }

            if (key.contains("dark")) {
                return toggleQuickTileOrPanel(ctx, "Dark Mode",
                        new String[]{"dark mode", "dark theme", "डार्क मोड", "night mode"},
                        parseDesiredState(val, null),
                        Settings.ACTION_DISPLAY_SETTINGS);
            }

            if (key.contains("battery") || key.contains("power")) {
                return toggleQuickTileOrPanel(ctx, "Power Saving",
                        new String[]{"power saving", "battery saver", "बैटरी सेवर", "पावर सेविंग"},
                        parseDesiredState(val, null),
                        Settings.ACTION_BATTERY_SAVER_SETTINGS);
            }

            if (key.contains("airplane") || key.contains("aeroplane") || key.contains("flight")) {
                return toggleQuickTileOrPanel(ctx, "Flight Mode",
                        new String[]{"flight mode", "airplane mode", "aeroplane mode", "फ्लाइट मोड"},
                        parseDesiredState(val, null),
                        Settings.ACTION_AIRPLANE_MODE_SETTINGS);
            }

            if (key.contains("nfc")) {
                return toggleQuickTileOrPanel(ctx, "NFC",
                        new String[]{"nfc"},
                        parseDesiredState(val, null),
                        Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_NFC : Settings.ACTION_WIRELESS_SETTINGS);
            }

            return openSettingsPage(ctx, !val.isEmpty() ? val : key);
        } catch (Exception e) {
            return err("Setting error: " + e.getMessage());
        }
    }

    private static JSONObject setFlashlight(Context ctx, Boolean desiredOn) {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return err("CameraManager unavailable");
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                if (Boolean.TRUE.equals(ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) {
                    boolean next = desiredOn != null ? desiredOn : true;
                    cm.setTorchMode(id, next);
                    return ok((next ? "🔦 फ्लैशलाइट चालू" : "🔦 फ्लैशलाइट बंद") + " कर दी।");
                }
            }
            return err("डिवाइस में फ्लैश नहीं मिला।");
        } catch (Exception e) {
            return err("Flashlight error: " + e.getMessage());
        }
    }

    private static JSONObject adjustVolume(Context ctx, int stream, String val, int amount) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return err("AudioManager unavailable");
        int max = Math.max(1, am.getStreamMaxVolume(stream));
        int cur = am.getStreamVolume(stream);
        int next;

        if ("up".equals(val) || "increase".equals(val) || "high".equals(val) || val.contains("बढ़ा")) {
            next = Math.min(max, cur + Math.max(1, Math.round(max * 0.2f)));
        } else if ("down".equals(val) || "decrease".equals(val) || "low".equals(val) || val.contains("कम")) {
            next = Math.max(0, cur - Math.max(1, Math.round(max * 0.2f)));
        } else if ("mute".equals(val) || "zero".equals(val) || "off".equals(val) || "0".equals(val)) {
            next = 0;
        } else if ("max".equals(val) || "full".equals(val) || "100".equals(val)) {
            next = max;
        } else {
            int pct = amount >= 0 ? amount : extractInt(val, -1);
            if (pct >= 0) {
                next = Math.max(0, Math.min(max, Math.round((Math.min(100, pct) / 100f) * max)));
            } else {
                next = Math.min(max, cur + Math.max(1, Math.round(max * 0.15f)));
            }
        }
        am.setStreamVolume(stream, next, AudioManager.FLAG_SHOW_UI);
        int pctNow = Math.round((next * 100f) / max);
        return ok("🔊 वॉल्यूम " + pctNow + "% सेट कर दिया।");
    }

    private static JSONObject setRingerMode(Context ctx, String mode) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return err("AudioManager unavailable");
        String m = mode == null ? "" : mode.toLowerCase(Locale.US);
        int targetMode = AudioManager.RINGER_MODE_NORMAL;
        String label = "सामान्य (Ring)";
        if (m.contains("silent") || m.contains("साइलेंट") || m.contains("mute") || m.contains("off")) {
            targetMode = AudioManager.RINGER_MODE_SILENT;
            label = "साइलेंट (Silent)";
        } else if (m.contains("vibrate") || m.contains("वाइब्रेट")) {
            targetMode = AudioManager.RINGER_MODE_VIBRATE;
            label = "वाइब्रेट (Vibrate)";
        }
        try {
            am.setRingerMode(targetMode);
            return ok("🔔 फोन को " + label + " मोड पर सेट कर दिया।");
        } catch (SecurityException se) {
            if (!hasDndAccess(ctx)) {
                openDndSettingsPermission(ctx);
                return ok("🔔 साइलेंट/DND परमिशन स्क्रीन खोल दी है—बस 'Jarvis' को Allow कर दें!");
            }
            return err("Ringer permission needed: " + se.getMessage());
        }
    }

    private static JSONObject setDndMode(Context ctx, Boolean enable) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean on = enable == null || enable;
        if (nm != null && hasDndAccess(ctx)) {
            nm.setInterruptionFilter(on
                    ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    : NotificationManager.INTERRUPTION_FILTER_ALL);
            return ok(on ? "🌙 Do Not Disturb (DND) चालू कर दिया।" : "☀️ Do Not Disturb (DND) बंद कर दिया।");
        }
        JSONObject quick = toggleQuickTileOrPanel(ctx, "Do Not Disturb",
                new String[]{"do not disturb", "dnd", "डिस्टर्ब"},
                on, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
        if (!quick.optBoolean("success", false)) {
            openDndSettingsPermission(ctx);
            return ok("🌙 DND कंट्रोल के लिए DND एक्सेस सेटिंग खोल दी है—'Jarvis' को Allow करें।");
        }
        return quick;
    }

    private static JSONObject setBrightness(Context ctx, String val, int amount) {
        if (!canWriteSettings(ctx)) {
            openWriteSettingsPermission(ctx);
            return ok("☀️ ब्राइटनेस बदलने के लिए 'Modify system settings' स्क्रीन खोली है—एक बार Jarvis को ऑन कर दें, फिर सीधे बदल जाएगा!");
        }
        if ("auto".equals(val) || val.contains("ऑटो")) {
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
            return ok("☀️ ऑटो-ब्राइटनेस चालू कर दी।");
        }

        int pct = amount >= 0 ? amount : extractInt(val, -1);
        if (pct < 0) {
            if ("max".equals(val) || "full".equals(val) || val.contains("फुल") || val.contains("तेज़")) pct = 100;
            else if ("high".equals(val) || "up".equals(val) || val.contains("बढ़ा")) pct = 85;
            else if ("mid".equals(val) || "medium".equals(val) || "half".equals(val)) pct = 50;
            else if ("low".equals(val) || "dim".equals(val) || "down".equals(val) || val.contains("कम")) pct = 18;
            else pct = 65;
        }
        pct = Math.max(1, Math.min(100, pct));
        int level = Math.max(4, Math.min(255, Math.round((pct / 100f) * 255f)));
        Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, level);
        return ok("☀️ स्क्रीन ब्राइटनेस " + pct + "% सेट कर दी।");
    }

    private static JSONObject setScreenTimeout(Context ctx, int sec) {
        if (!canWriteSettings(ctx)) {
            openWriteSettingsPermission(ctx);
            return ok("⏱️ स्क्रीन टाइमआउट बदलने के लिए 'Modify system settings' खोला है—Jarvis को ऑन कर दें।");
        }
        int clamped = Math.max(15, Math.min(1800, sec));
        Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, clamped * 1000);
        return ok("⏱️ स्क्रीन टाइमआउट " + clamped + " सेकंड सेट हो गया।");
    }

    private static JSONObject setAutoRotate(Context ctx, Boolean desiredOn) {
        if (canWriteSettings(ctx)) {
            int cur = Settings.System.getInt(ctx.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0);
            boolean next = desiredOn != null ? desiredOn : (cur == 0);
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, next ? 1 : 0);
            return ok(next ? "🔄 ऑटो-रोटेट चालू कर दिया।" : "🔒 ऑटो-रोटेट लॉक (बंद) कर दिया।");
        }
        return toggleQuickTileOrPanel(ctx, "Auto Rotate",
                new String[]{"auto rotate", "auto-rotate", "portrait", "रोटेट"},
                desiredOn, Settings.ACTION_DISPLAY_SETTINGS);
    }

    private static JSONObject toggleQuickTileOrPanel(
            Context ctx,
            String friendlyName,
            String[] tileAliases,
            Boolean desiredOn,
            String fallbackSettingsAction) {
        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
        if (acc != null) {
            try {
                acc.performAction(new JSONObject().put("action", "global_action").put("globalAction", "quick_settings"));
                Thread.sleep(540);
                JSONObject tile = findQuickTile(acc, tileAliases);
                if (tile == null) {
                    // Check second page of Quick Settings tiles
                    acc.performAction(new JSONObject().put("action", "swipe").put("direction", "left").put("durationMs", 240));
                    Thread.sleep(360);
                    tile = findQuickTile(acc, tileAliases);
                }
                if (tile != null) {
                    Boolean current = inferNodeOnState(tile);
                    if (desiredOn != null && current != null && desiredOn.booleanValue() == current.booleanValue()) {
                        acc.performAction(new JSONObject().put("action", "global_action").put("globalAction", "back"));
                        return ok("⚙️ " + friendlyName + " पहले से " + (desiredOn ? "चालू" : "बंद") + " है।");
                    }
                    acc.performAction(new JSONObject().put("action", "tap")
                            .put("x", tile.optInt("cx"))
                            .put("y", tile.optInt("cy")));
                    Thread.sleep(320);
                    acc.performAction(new JSONObject().put("action", "global_action").put("globalAction", "back"));
                    String st = desiredOn != null ? (desiredOn ? "चालू" : "बंद") : "टॉगल";
                    return ok("⚙️ Quick Settings से " + friendlyName + " " + st + " कर दिया!");
                }
                acc.performAction(new JSONObject().put("action", "global_action").put("globalAction", "back"));
            } catch (Exception ignored) {}
        }

        try {
            Intent i = new Intent(fallbackSettingsAction);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return ok("⚙️ " + friendlyName + " सेटिंग पैनल खोल दिया है—बस 1 टैप में चालू/बंद करें (या पूरी ऑटोमेशन के लिए Accessibility ऑन रखें)।");
        } catch (Exception e) {
            return err("Settings panel open failed: " + e.getMessage());
        }
    }

    private static JSONObject findQuickTile(JarvisAccessibilityService acc, String[] aliases) {
        JSONObject scr = acc.readScreen(50);
        JSONArray nodes = scr.optJSONArray("nodes");
        if (nodes == null) return null;
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.optJSONObject(i);
            if (n == null) continue;
            String hay = (n.optString("text", "") + " " + n.optString("desc", "") + " " + n.optString("id", ""))
                    .toLowerCase(Locale.US);
            for (String al : aliases) {
                if (hay.contains(al)) return n;
            }
        }
        return null;
    }

    private static Boolean inferNodeOnState(JSONObject n) {
        if (n.optBoolean("checkable", false)) {
            return n.optBoolean("checked", false);
        }
        String s = (n.optString("state", "") + " " + n.optString("desc", "") + " " + n.optString("text", ""))
                .toLowerCase(Locale.US);
        if (s.contains(" on") || s.contains(",on") || s.contains("चालू") || s.endsWith("on")) return Boolean.TRUE;
        if (s.contains(" off") || s.contains(",off") || s.contains("बंद") || s.endsWith("off")) return Boolean.FALSE;
        return null;
    }

    public static JSONObject openSettingsPage(Context ctx, String target) {
        String k = target == null ? "" : target.trim().toLowerCase(Locale.US);
        String act = Settings.ACTION_SETTINGS;
        if (k.contains("write") || k.contains("modify")) {
            openWriteSettingsPermission(ctx);
            return ok("Modify System Settings खोला गया।");
        }
        if (k.contains("dnd") || k.contains("disturb")) {
            openDndSettingsPermission(ctx);
            return ok("DND Access Settings खोला गया।");
        }
        if (k.contains("wifi") || k.contains("wi-fi")) act = Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : Settings.ACTION_WIFI_SETTINGS;
        else if (k.contains("bluetooth")) act = Settings.ACTION_BLUETOOTH_SETTINGS;
        else if (k.contains("display") || k.contains("screen") || k.contains("bright")) act = Settings.ACTION_DISPLAY_SETTINGS;
        else if (k.contains("sound") || k.contains("volume")) act = Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_VOLUME : Settings.ACTION_SOUND_SETTINGS;
        else if (k.contains("battery") || k.contains("power")) act = Settings.ACTION_BATTERY_SAVER_SETTINGS;
        else if (k.contains("location") || k.contains("gps")) act = Settings.ACTION_LOCATION_SOURCE_SETTINGS;
        else if (k.contains("app")) act = Settings.ACTION_APPLICATION_SETTINGS;
        else if (k.contains("access")) act = Settings.ACTION_ACCESSIBILITY_SETTINGS;
        else if (k.contains("airplane") || k.contains("flight")) act = Settings.ACTION_AIRPLANE_MODE_SETTINGS;
        try {
            Intent i = new Intent(act);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return ok("⚙️ सेटिंग पेज (" + (k.isEmpty() ? "System" : k) + ") खोल दिया।");
        } catch (Exception e) {
            return err("Settings open failed: " + e.getMessage());
        }
    }

    private static Boolean parseDesiredState(String val, Boolean fallback) {
        if (val == null || val.isEmpty()) return fallback;
        String v = val.toLowerCase(Locale.US);
        if (v.contains("on") || v.contains("enable") || v.contains("start") || v.contains("true")
                || v.contains("चालू") || v.contains("ऑन")) return Boolean.TRUE;
        if (v.contains("off") || v.contains("disable") || v.contains("stop") || v.contains("false")
                || v.contains("बंद") || v.contains("ऑफ")) return Boolean.FALSE;
        return fallback;
    }

    private static int extractInt(String s, int def) {
        if (s == null) return def;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)").matcher(s);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (Exception ignored) {}
        }
        return def;
    }

    public static JSONObject tryHandlePrompt(Context ctx, String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String low = raw.toLowerCase(Locale.US);
        boolean on = low.contains("on") || low.contains("enable") || low.contains("चालू")
                || low.contains("ऑन") || low.contains("जला") || low.contains("खोल");
        boolean off = low.contains("off") || low.contains("disable") || low.contains("बंद")
                || low.contains("ऑफ") || low.contains("बुझा");
        String stateVal = on ? "on" : (off ? "off" : "");

        if (low.contains("flashlight") || low.contains("torch") || low.contains("फ्लैश") || low.contains("टॉर्च")) {
            return executeSetting(ctx, "torch", stateVal.isEmpty() ? "on" : stateVal, -1);
        }
        if (low.contains("wifi") || low.contains("wi-fi") || low.contains("वाईफाई") || low.contains("वाई-फाई")) {
            return executeSetting(ctx, "wifi", stateVal, -1);
        }
        if (low.contains("bluetooth") || low.contains("ब्लूटूथ")) {
            return executeSetting(ctx, "bluetooth", stateVal, -1);
        }
        if (low.contains("hotspot") || low.contains("हॉटस्पॉट")) {
            return executeSetting(ctx, "hotspot", stateVal, -1);
        }
        if (low.contains("mobile data") || low.contains("मोबाइल डेटा") || (low.contains("data ") && (on || off))) {
            return executeSetting(ctx, "mobile_data", stateVal, -1);
        }
        if (low.contains("dark mode") || low.contains("डार्क मोड") || low.contains("night mode")) {
            return executeSetting(ctx, "dark_mode", stateVal, -1);
        }
        if (low.contains("auto rotate") || low.contains("ऑटो रोटेट")) {
            return executeSetting(ctx, "auto_rotate", stateVal, -1);
        }
        if (low.contains("airplane") || low.contains("aeroplane") || low.contains("flight mode") || low.contains("फ्लाइट मोड")) {
            return executeSetting(ctx, "airplane", stateVal, -1);
        }
        if (low.contains("battery saver") || low.contains("power saving") || low.contains("बैटरी सेवर")) {
            return executeSetting(ctx, "battery_saver", stateVal, -1);
        }
        if ((low.contains("location") || low.contains("gps") || low.contains("लोकेशन")) && (on || off)) {
            return executeSetting(ctx, "location", stateVal, -1);
        }
        if (low.contains("dnd") || low.contains("do not disturb") || low.contains("डिस्टर्ब")) {
            return executeSetting(ctx, "dnd", stateVal.isEmpty() ? "on" : stateVal, -1);
        }
        if (low.contains("silent mode") || low.contains("phone silent") || low.equals("silent") || low.contains("साइलेंट कर")) {
            return executeSetting(ctx, "silent", "silent", -1);
        }
        if (low.contains("vibrate mode") || low.contains("वाइब्रेट मोड") || low.contains("वाइब्रेट कर")) {
            return executeSetting(ctx, "vibrate", "vibrate", -1);
        }
        if (low.contains("ring mode") || low.contains("सामान्य मोड") || low.contains("साइलेंट हटा")) {
            return executeSetting(ctx, "ring", "ring", -1);
        }
        if (low.contains("brightness") || low.contains("ब्राइटनेस") || low.contains("रोशनी")) {
            String bv = low.contains("auto") || low.contains("ऑटो") ? "auto"
                    : (low.contains("full") || low.contains("max") || low.contains("फुल") ? "max"
                    : (low.contains("कम") || low.contains("low") ? "low"
                    : (low.contains("बढ़ा") || low.contains("high") ? "high" : "")));
            int num = extractInt(raw, -1);
            return executeSetting(ctx, "brightness", num >= 0 ? String.valueOf(num) : bv, num);
        }
        if (low.contains("volume") || low.contains("वॉल्यूम")
                || (low.contains("आवाज़") && (low.contains("बढ़ा") || low.contains("कम") || low.contains("फुल") || low.contains("म्यूट")))) {
            String stream = low.contains("ring") ? "ring_volume" : (low.contains("alarm") ? "alarm_volume" : "volume");
            String vv = low.contains("mute") || low.contains("म्यूट") ? "mute"
                    : (low.contains("full") || low.contains("max") || low.contains("फुल") ? "max"
                    : (low.contains("कम") || low.contains("down") || low.contains("low") ? "down" : "up"));
            int num = extractInt(raw, -1);
            return executeSetting(ctx, stream, num >= 0 ? String.valueOf(num) : vv, num);
        }
        if (low.contains("screen timeout") || low.contains("स्क्रीन टाइमआउट")) {
            int sec = extractInt(raw, 60);
            return executeSetting(ctx, "screen_timeout", String.valueOf(sec), sec);
        }
        if ((low.contains("notification") || low.contains("नोटिफ़िकेशन") || low.contains("नोटिफिकेशन") || low.contains("क्या आया") || low.contains("kya aaya"))
                && (low.contains("padh") || low.contains("read") || low.contains("bata") || low.contains("check")
                || low.contains("dikha") || low.contains("पढ़") || low.contains("बता") || low.contains("list") || low.contains("आया"))) {
            String appFilter = "";
            for (String ap : new String[]{"whatsapp", "instagram", "telegram", "gmail", "paytm", "phonepe", "gpay", "youtube", "messages", "sms"}) {
                if (low.contains(ap)) { appFilter = ap; break; }
            }
            return readNotifications(ctx, appFilter, 10, true);
        }
        if (low.contains("next song") || low.contains("next track") || low.contains("agla gaana") || low.contains("अगला गाना") || low.contains("skip song")) {
            return dispatchMediaControl(ctx, "next");
        }
        if (low.contains("previous song") || low.contains("prev song") || low.contains("pichla gaana") || low.contains("पिछला गाना")) {
            return dispatchMediaControl(ctx, "previous");
        }
        if (low.contains("pause song") || low.contains("pause music") || low.contains("gaana roko") || low.contains("गाना रोको")
                || low.contains("music roko") || low.contains("म्यूजिक रोको") || low.equals("pause") || low.equals("stop music")) {
            return dispatchMediaControl(ctx, "pause");
        }
        if (low.equals("resume music") || low.equals("resume song") || low.equals("play pause") || low.equals("play music")
                || low.equals("gaana chalao") || low.equals("गाना चलाओ")) {
            return dispatchMediaControl(ctx, "play-pause");
        }
        if (low.contains("timer") || low.contains("टाइमर")) {
            return parseAndStartTimer(ctx, raw, low);
        }
        if ((low.contains("alarm") || low.contains("अलार्म")) && !low.contains("volume") && !low.contains("वॉल्यूम")) {
            return parseAndSetAlarm(ctx, raw, low);
        }
        if (low.contains("reminder") || low.contains("रिमाइंडर") || low.contains("yaad dila") || low.contains("याद दिला")
                || (low.contains("calendar") && (low.contains("add") || low.contains("set") || low.contains("event")))) {
            return parseAndCreateReminder(ctx, raw, low);
        }
        if ((low.contains("screenshot") || low.contains("स्क्रीनशॉट"))
                && !low.contains("bhej") && !low.contains("share")) {
            return takeSystemScreenshot(ctx);
        }
        if (low.contains("selfie") || low.contains("सेल्फी") || low.contains("camera khol") || low.contains("कैमरा खोल")
                || low.contains("open camera") || ((low.contains("photo") || low.contains("फोटो"))
                && (low.contains("khich") || low.contains("lo") || low.contains("take") || low.contains("खींच") || low.contains("लो")))) {
            boolean selfie = low.contains("selfie") || low.contains("सेल्फी") || low.contains("front");
            return openCamera(ctx, selfie);
        }
        if (low.contains("number") || low.contains("नंबर") || low.contains("contact") || low.contains("कॉन्टैक्ट")) {
            JSONObject contactHit = tryPromptContactLookup(ctx, raw);
            if (contactHit != null) return contactHit;
        }
        if (low.contains("missed call") || low.contains("call log") || low.contains("recent call") || low.contains("कॉल लॉग") || low.contains("मिस्ड कॉल")) {
            return readCallLogs(ctx, 10);
        }
        if ((low.contains("sms") || low.contains("otp") || low.contains("एसएमएस") || low.contains("ओटीपी"))
                && (low.contains("padh") || low.contains("read") || low.contains("bata") || low.contains("check") || low.contains("dikha") || low.contains("लास्ट") || low.contains("last"))) {
            return readSmsList(ctx, 8);
        }
        if (low.contains("storage") || low.contains("स्टोरेज") || low.contains("कितनी जगह") || low.contains("space bacha")) {
            return getStorageInfoJson(ctx);
        }
        JSONObject mathHit = tryEvaluateQuickMath(raw, low);
        if (mathHit != null) return mathHit;
        if (low.contains("setting") || low.contains("सेटिंग")) {
            return openSettingsPage(ctx, raw);
        }
        return null;
    }

    public static JSONObject dispatchMediaControl(Context ctx, String rawCmd) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return err("AudioManager unavailable");
        String cmd = rawCmd == null ? "play-pause" : rawCmd.trim().toLowerCase(Locale.US);
        int keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        String desc = "Play/Pause टॉग़ल कर दिया।";
        if (cmd.contains("next") || cmd.contains("skip") || cmd.contains("agla")) {
            keyCode = KeyEvent.KEYCODE_MEDIA_NEXT;
            desc = "अगला ट्रैक चला दिया।";
        } else if (cmd.contains("prev") || cmd.contains("pichla") || cmd.contains("back")) {
            keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            desc = "पिछला ट्रैक चला दिया।";
        } else if (cmd.equals("pause") || cmd.contains("rok")) {
            keyCode = KeyEvent.KEYCODE_MEDIA_PAUSE;
            desc = "म्यूजिक/मीडिया पॉज़ कर दिया।";
        } else if (cmd.equals("play") || cmd.contains("resume") || cmd.contains("start")) {
            keyCode = KeyEvent.KEYCODE_MEDIA_PLAY;
            desc = "म्यूजिक/मीडिया चला दिया।";
        } else if (cmd.contains("stop")) {
            keyCode = KeyEvent.KEYCODE_MEDIA_STOP;
            desc = "मीडिया रोक दिया।";
        }
        try {
            long now = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
            return ok("⏯️ " + desc);
        } catch (Exception e) {
            return err("Media key error: " + e.getMessage());
        }
    }

    public static JSONObject handleAlarmOrTimer(Context ctx, JSONObject payload) {
        try {
            if (payload == null) payload = new JSONObject();
            String mode = payload.optString("mode", payload.optString("action", "")).trim().toLowerCase(Locale.US);
            String label = payload.optString("label", payload.optString("message", "JARVIS")).trim();
            if (label.isEmpty()) label = "JARVIS";
            boolean skipUi = payload.optBoolean("skipUi", true);

            if ("show".equals(mode) || "list".equals(mode)) {
                Intent i = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return ok("⏰ अलार्म लिस्ट खोल दी गई।");
            }

            if ("timer".equals(mode) || (payload.has("seconds") && !payload.has("hour"))) {
                int seconds = payload.optInt("seconds", payload.optInt("length", 60));
                if (seconds <= 0) seconds = 60;
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    ctx.startActivity(i);
                } catch (Exception e) {
                    i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                    ctx.startActivity(i);
                }
                return ok("⏱️ " + formatSecondsLabel(seconds) + " का टाइमर सेट कर दिया!");
            }

            int hour = payload.optInt("hour", -1);
            int minute = payload.optInt("minute", 0);
            if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
                Intent i = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return ok("⏰ अलार्म ऐप खोल दिया है—समय चुनें।");
            }
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(i);
            } catch (Exception e) {
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                ctx.startActivity(i);
            }
            return ok(String.format(Locale.US, "⏰ %02d:%02d का अलार्म सेट कर दिया!", hour, minute));
        } catch (Exception e) {
            return err("Alarm/Timer error: " + e.getMessage());
        }
    }

    public static JSONObject readNotifications(Context ctx, String filterApp, int limit, boolean openSettingsIfDisabled) {
        try {
            JarvisNotificationService svc = JarvisNotificationService.getInstance();
            if (svc == null) {
                if (openSettingsIfDisabled) {
                    try {
                        Intent ni = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                        ni.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(ni);
                    } catch (Exception ignored) {}
                }
                JSONObject e = err("Notification Access बंद है। पहले Jarvis को Notification Access दें।");
                e.put("needsPermission", true);
                return e;
            }
            int max = Math.max(1, Math.min(30, limit));
            JSONArray all = svc.listActiveNotifications(max * 2);
            JSONArray filtered = new JSONArray();
            String q = filterApp == null ? "" : filterApp.trim().toLowerCase(Locale.US);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < all.length() && filtered.length() < max; i++) {
                JSONObject n = all.optJSONObject(i);
                if (n == null) continue;
                String pkg = n.optString("packageName", n.optString("package", ""));
                String title = n.optString("title", "").trim();
                String text = n.optString("text", "").trim();
                if (title.isEmpty() && text.isEmpty()) continue;
                String hay = (pkg + " " + title + " " + text).toLowerCase(Locale.US);
                if (!q.isEmpty() && !hay.contains(q)) continue;
                filtered.put(n);
                if (filtered.length() <= 6) {
                    String appShort = pkg.contains(".") ? pkg.substring(pkg.lastIndexOf('.') + 1) : pkg;
                    sb.append(filtered.length()).append(") ").append(title.isEmpty() ? appShort : title);
                    if (!text.isEmpty()) sb.append(": ").append(text.length() > 80 ? text.substring(0, 80) + "..." : text);
                    sb.append("\n");
                }
            }
            JSONObject res = new JSONObject();
            res.put("success", true).put("count", filtered.length()).put("notifications", filtered);
            if (filtered.length() == 0) {
                res.put("message", q.isEmpty() ? "🔔 अभी कोई नया नोटिफ़िकेशन नहीं है।" : ("🔔 " + filterApp + " का कोई नया नोटिफ़िकेशन नहीं है।"));
            } else {
                res.put("message", "🔔 " + filtered.length() + " नोटिफ़िकेशन:\n" + sb.toString().trim());
            }
            return res;
        } catch (Exception e) {
            return err("Notification read error: " + e.getMessage());
        }
    }

    private static JSONObject parseAndStartTimer(Context ctx, String raw, String low) {
        try {
            if (low.contains("cancel") || low.contains("stop") || low.contains("band") || low.contains("dikha")
                    || low.contains("list") || low.contains("show") || low.contains("बंद") || low.contains("दिखा")) {
                Intent i = new Intent(AlarmClock.ACTION_SHOW_TIMERS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return ok("⏱️ टाइमर लिस्ट खोल दी गई।");
            }
            int sec = 0;
            Matcher hm = Pattern.compile("(\\d+)\\s*(?:hr|hrs|hour|hours|घंट[ेा]?)").matcher(low);
            if (hm.find()) sec += Integer.parseInt(hm.group(1)) * 3600;
            Matcher mm = Pattern.compile("(\\d+)\\s*(?:min|mins|minute|minutes|मिनट)").matcher(low);
            if (mm.find()) sec += Integer.parseInt(mm.group(1)) * 60;
            Matcher sm = Pattern.compile("(\\d+)\\s*(?:sec|secs|second|seconds|सेकंड)").matcher(low);
            if (sm.find()) sec += Integer.parseInt(sm.group(1));
            if (sec <= 0) {
                int num = extractInt(raw, 5);
                sec = num * 60;
            }
            return handleAlarmOrTimer(ctx, new JSONObject().put("mode", "timer").put("seconds", sec).put("skipUi", true));
        } catch (Exception e) {
            return err("Timer parse error: " + e.getMessage());
        }
    }

    private static JSONObject parseAndSetAlarm(Context ctx, String raw, String low) {
        try {
            Matcher tm = Pattern.compile("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|बजे)?", Pattern.CASE_INSENSITIVE).matcher(raw);
            if (!tm.find()) {
                return handleAlarmOrTimer(ctx, new JSONObject().put("mode", "show"));
            }
            int h = Integer.parseInt(tm.group(1));
            int m = tm.group(2) != null ? Integer.parseInt(tm.group(2)) : 0;
            String ap = tm.group(3) != null ? tm.group(3).toLowerCase(Locale.US) : "";
            if ((ap.equals("pm") || low.contains("shaam") || low.contains("evening") || low.contains("night")
                    || low.contains("शाम") || low.contains("रात") || low.contains("दोपहर")) && h >= 1 && h < 12) {
                h += 12;
            } else if ((ap.equals("am") || low.contains("subah") || low.contains("morning") || low.contains("सुबह")) && h == 12) {
                h = 0;
            }
            return handleAlarmOrTimer(ctx, new JSONObject().put("mode", "alarm").put("hour", h).put("minute", m).put("skipUi", true));
        } catch (Exception e) {
            return err("Alarm parse error: " + e.getMessage());
        }
    }

    private static String formatSecondsLabel(int sec) {
        int h = sec / 3600;
        int m = (sec % 3600) / 60;
        int s = sec % 60;
        if (h > 0) return (h + " घंटा " + (m > 0 ? m + " मिनट" : "")).trim();
        if (m > 0) return (m + " मिनट" + (s > 0 ? " " + s + " सेकंड" : "")).trim();
        return s + " सेकंड";
    }

    public static JSONObject openCamera(Context ctx, boolean frontSelfie) {
        try {
            Intent i = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (frontSelfie) {
                i.putExtra("android.intent.extras.CAMERA_FACING", 1);
                i.putExtra("com.google.assistant.extra.USE_FRONT_CAMERA", true);
            }
            ctx.startActivity(i);
            return ok(frontSelfie ? "🤳 फ्रंट सेल्फ़ी कैमरा खोल दिया!" : "📷 कैमरा खोल दिया!");
        } catch (Exception e) {
            return err("Camera open failed: " + e.getMessage());
        }
    }

    public static JSONObject takeSystemScreenshot(Context ctx) {
        try {
            JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
            if (acc == null) {
                return err("स्क्रीनशॉट लेने के लिए Accessibility सर्विस ऑन रखें।");
            }
            JSONObject r = acc.performAction(new JSONObject().put("action", "global_action").put("globalAction", "screenshot"));
            if (r.optBoolean("success", false)) {
                return ok("📸 स्क्रीनशॉट कैप्चर कर लिया!");
            }
            return r;
        } catch (Exception e) {
            return err("Screenshot failed: " + e.getMessage());
        }
    }

    public static JSONObject createCalendarReminder(Context ctx, JSONObject payload) {
        try {
            if (payload == null) payload = new JSONObject();
            String title = payload.optString("title", payload.optString("label", payload.optString("text", "Jarvis Reminder"))).trim();
            if (title.isEmpty()) title = "Jarvis Reminder";
            String desc = payload.optString("description", "").trim();
            int offsetDays = payload.optInt("offsetDays", 0);
            int durationMin = Math.max(5, payload.optInt("durationMin", 30));

            Calendar cal = Calendar.getInstance();
            if (offsetDays > 0) cal.add(Calendar.DAY_OF_YEAR, offsetDays);
            if (payload.has("hour") && payload.optInt("hour", -1) >= 0) {
                int h = Math.min(23, Math.max(0, payload.optInt("hour")));
                int m = Math.min(59, Math.max(0, payload.optInt("minute", 0)));
                cal.set(Calendar.HOUR_OF_DAY, h);
                cal.set(Calendar.MINUTE, m);
                cal.set(Calendar.SECOND, 0);
                if (offsetDays == 0 && cal.getTimeInMillis() < System.currentTimeMillis()) {
                    cal.add(Calendar.DAY_OF_YEAR, 1);
                }
            } else {
                cal.add(Calendar.HOUR_OF_DAY, 1);
                cal.set(Calendar.SECOND, 0);
            }
            long startMs = cal.getTimeInMillis();
            long endMs = startMs + durationMin * 60_000L;

            Intent i = new Intent(Intent.ACTION_INSERT)
                    .setData(CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, title)
                    .putExtra(CalendarContract.Events.DESCRIPTION, desc.isEmpty() ? "Added by J.A.R.V.I.S." : desc)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                    .putExtra(CalendarContract.Events.HAS_ALARM, 1)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);

            if (JarvisAccessibilityService.isServiceEnabled()) {
                new Thread(() -> {
                    try {
                        Thread.sleep(1150);
                        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                        if (acc != null) {
                            JSONObject t = acc.performAction(new JSONObject().put("action", "tap").put("text", "Save"));
                            if (!t.optBoolean("success", false)) {
                                acc.performAction(new JSONObject().put("action", "tap").put("text", "सेव"));
                            }
                        }
                    } catch (Exception ignored) {}
                }, "JarvisCalendarSave").start();
            }

            String whenStr = String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
            return ok("📅 कैलेंडर रिमाइंडर सेट (" + whenStr + "): " + title);
        } catch (Exception e) {
            return err("Reminder failed: " + e.getMessage());
        }
    }

    public static JSONObject searchContactsJson(Context ctx, String query, int limit) {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                return err("कॉन्टैक्ट्स देखने के लिए Read Contacts परमिशन दें।");
            }
            int max = Math.max(1, Math.min(40, limit <= 0 ? 15 : limit));
            String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
            JSONArray contacts = new JSONArray();
            Set<String> seen = new LinkedHashSet<>();

            String sel = q.isEmpty() ? null
                    : (ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ? OR " + ContactsContract.CommonDataKinds.Phone.NUMBER + " LIKE ?");
            String[] selArgs = q.isEmpty() ? null : new String[]{"%" + q + "%", "%" + q + "%"};

            try (Cursor c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                    sel, selArgs, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC")) {
                if (c != null) {
                    while (c.moveToNext() && contacts.length() < max) {
                        String name = c.getString(0);
                        String num = c.getString(1);
                        if (num == null || num.trim().isEmpty()) continue;
                        String normKey = (name == null ? "" : name.trim().toLowerCase(Locale.US)) + "|" + num.replaceAll("[^0-9+]", "");
                        if (!seen.add(normKey)) continue;
                        contacts.put(new JSONObject()
                                .put("name", name == null ? "" : name.trim())
                                .put("number", num.trim()));
                    }
                }
            }
            JSONObject res = new JSONObject();
            res.put("success", true).put("count", contacts.length()).put("contacts", contacts);
            if (contacts.length() == 0) {
                res.put("message", q.isEmpty() ? "कोई कॉन्टैक्ट नहीं मिला।" : ("\"" + query + "\" नाम का कोई कॉन्टैक्ट नहीं मिला।"));
            } else {
                StringBuilder sb = new StringBuilder("📒 ");
                for (int i = 0; i < Math.min(4, contacts.length()); i++) {
                    JSONObject item = contacts.getJSONObject(i);
                    if (i > 0) sb.append(", ");
                    sb.append(item.optString("name")).append(": ").append(item.optString("number"));
                }
                res.put("message", sb.toString());
            }
            return res;
        } catch (Exception e) {
            return err("Contacts lookup error: " + e.getMessage());
        }
    }

    private static JSONObject tryPromptContactLookup(Context ctx, String raw) {
        Matcher m1 = Pattern.compile("(?i)^(.+?)\\s+(?:ka|ki|ke|का|की|के)\\s+(?:phone\\s+|mobile\\s+|फ़ोन\\s+|मोबाइल\\s+)?(?:number|no\\.?|नंबर)\\s*(?:kya\\s+hai|batao|bata|dikhao|do|क्या\\s+है|बताओ|बता|दो)?[?।\\s]*$").matcher(raw.trim());
        String target = "";
        if (m1.find()) {
            target = m1.group(1).replaceAll("(?i)(jarvis|जार्विस|bhai|bro|zara|जरा|mujhe|मुझे)", "").trim();
        } else {
            Matcher m2 = Pattern.compile("(?i)^(?:find|search|lookup|get|check|show|खोजो|ढूंढो|बताओ)?\\s*(?:contact|phone number|number|कॉन्टैक्ट|नंबर)\\s+(?:of|for|ka|का)?\\s*(.+)$").matcher(raw.trim());
            if (m2.find()) target = m2.group(1).trim();
        }
        if (target.length() >= 2 && !target.matches("\\d+")) {
            return searchContactsJson(ctx, target, 8);
        }
        return null;
    }

    private static JSONObject parseAndCreateReminder(Context ctx, String raw, String low) {
        try {
            int offsetDays = (low.contains("parso") || low.contains("परसों")) ? 2
                    : ((low.contains("kal") || low.contains("tomorrow") || low.contains("कल")) ? 1 : 0);
            int hour = -1, minute = 0;
            Matcher tm = Pattern.compile("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|बजे)?", Pattern.CASE_INSENSITIVE).matcher(raw);
            if (tm.find()) {
                hour = Integer.parseInt(tm.group(1));
                minute = tm.group(2) != null ? Integer.parseInt(tm.group(2)) : 0;
                String ap = tm.group(3) != null ? tm.group(3).toLowerCase(Locale.US) : "";
                if ((ap.equals("pm") || low.contains("shaam") || low.contains("evening") || low.contains("night")
                        || low.contains("शाम") || low.contains("रात") || low.contains("दोपहर")) && hour >= 1 && hour < 12) {
                    hour += 12;
                } else if ((ap.equals("am") || low.contains("subah") || low.contains("morning") || low.contains("सुबह")) && hour == 12) {
                    hour = 0;
                }
            }
            String title = raw.replaceAll("(?i)(jarvis|जार्विस|kal|aaj|parso|कल|आज|परसों|tomorrow|subah|shaam|raat|सुबह|शाम|रात|reminder|calendar|yaad dila|रिमाइंडर|याद दिलाओ|याद दिला|lagao|laga do|set karo|set|लगाओ|लगा दो|सेट करो|ka|ki|ke|ko|का|की|के|को|baje|बजे|am|pm)", " ")
                    .replaceAll("\\b\\d{1,2}(:\\d{2})?\\b", " ")
                    .replaceAll("\\s+", " ").trim();
            if (title.length() < 2) title = "Jarvis Reminder";
            return createCalendarReminder(ctx, new JSONObject()
                    .put("title", title)
                    .put("hour", hour)
                    .put("minute", minute)
                    .put("offsetDays", offsetDays));
        } catch (Exception e) {
            return err("Reminder parse error: " + e.getMessage());
        }
    }

    private static JSONObject tryEvaluateQuickMath(String raw, String low) {
        try {
            // 1. Percentage: "2500 ka 18%" or "18% of 2500"
            Matcher pm1 = Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*(?:ka|का)\\s*(\\d+(?:\\.\\d+)?)\\s*(?:%|percent|प्रतिशत)").matcher(raw);
            if (pm1.find()) {
                double base = Double.parseDouble(pm1.group(1));
                double pct = Double.parseDouble(pm1.group(2));
                return ok("🧮 " + fmtNum(base) + " का " + fmtNum(pct) + "% = **" + fmtNum((base * pct) / 100.0) + "**");
            }
            Matcher pm2 = Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*(?:%|percent|प्रतिशत)\\s*(?:of|का)\\s*(\\d+(?:\\.\\d+)?)").matcher(raw);
            if (pm2.find()) {
                double pct = Double.parseDouble(pm2.group(1));
                double base = Double.parseDouble(pm2.group(2));
                return ok("🧮 " + fmtNum(pct) + "% of " + fmtNum(base) + " = **" + fmtNum((base * pct) / 100.0) + "**");
            }
            // 2. Square root
            Matcher sqm = Pattern.compile("(?i)(?:sqrt|square\\s*root\\s*(?:of)?)\\s*(\\d+(?:\\.\\d+)?)").matcher(raw);
            if (sqm.find()) {
                double v = Double.parseDouble(sqm.group(1));
                return ok("🧮 √" + fmtNum(v) + " = **" + fmtNum(Math.sqrt(v)) + "**");
            }
            // 3. Direct arithmetic expressions (avoid phone numbers/dates like 2026-12-05 or 10:30)
            String exprCandidate = raw.replaceAll("(?i)(calculate|calc|compute|what is|kitna hota hai|kitna hoga|कितना होगा|कितना होता है|हिसाब|\\?|=|jarvis|जार्विस)", " ")
                    .replace('×', '*').replace('÷', '/').trim();
            if (!exprCandidate.matches(".*\\d{4}-\\d{2}-\\d{2}.*")
                    && !exprCandidate.matches("\\+?\\d{4,6}-\\d{4,6}")
                    && exprCandidate.matches("[\\d.\\s()+\\-*/^]+")
                    && exprCandidate.matches(".*[+\\-*/^].*")) {
                double ans = new MathExprParser(exprCandidate).parse();
                if (!Double.isNaN(ans) && !Double.isInfinite(ans)) {
                    return ok("🧮 " + exprCandidate.replaceAll("\\s+", " ").trim() + " = **" + fmtNum(ans) + "**");
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String fmtNum(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.US, "%.4f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static final class MathExprParser {
        private final String s;
        private int pos = -1, ch;
        MathExprParser(String str) { this.s = str; }
        void next() { ch = (++pos < s.length()) ? s.charAt(pos) : -1; }
        boolean eat(int c) { while (ch == ' ') next(); if (ch == c) { next(); return true; } return false; }
        double parse() {
            next();
            double x = parseExpr();
            while (ch == ' ') next();
            if (pos < s.length()) throw new IllegalArgumentException("Unexpected char");
            return x;
        }
        double parseExpr() {
            double x = parseTerm();
            for (;;) {
                if (eat('+')) x += parseTerm();
                else if (eat('-')) x -= parseTerm();
                else return x;
            }
        }
        double parseTerm() {
            double x = parseFactor();
            for (;;) {
                if (eat('*')) x *= parseFactor();
                else if (eat('/')) {
                    double d = parseFactor();
                    if (Math.abs(d) < 1e-12) return Double.NaN;
                    x /= d;
                } else return x;
            }
        }
        double parseFactor() {
            if (eat('+')) return parseFactor();
            if (eat('-')) return -parseFactor();
            double x;
            int start = pos;
            if (eat('(')) {
                x = parseExpr();
                eat(')');
            } else {
                while ((ch >= '0' && ch <= '9') || ch == '.') next();
                if (pos == start) throw new IllegalArgumentException("Num expected");
                x = Double.parseDouble(s.substring(start, pos));
            }
            if (eat('^')) x = Math.pow(x, parseFactor());
            return x;
        }
    }

    public static JSONObject readSmsList(Context ctx, int limit) {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                return err("SMS पढ़ने के लिए Permissions में 'Read SMS' ऑन करें।");
            }
            int max = Math.max(1, Math.min(30, limit <= 0 ? 10 : limit));
            JSONArray msgs = new JSONArray();
            StringBuilder sb = new StringBuilder();
            try (Cursor c = ctx.getContentResolver().query(
                    Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE},
                    null, null, Telephony.Sms.DATE + " DESC")) {
                if (c != null) {
                    while (c.moveToNext() && msgs.length() < max) {
                        String addr = c.getString(0);
                        String body = c.getString(1);
                        long dt = c.getLong(2);
                        int type = c.getInt(3);
                        msgs.put(new JSONObject()
                                .put("address", addr == null ? "" : addr)
                                .put("body", body == null ? "" : body)
                                .put("date", dt)
                                .put("type", type == Telephony.Sms.MESSAGE_TYPE_SENT ? "sent" : "inbox"));
                        if (msgs.length() <= 4 && body != null) {
                            sb.append(msgs.length()).append(") ").append(addr).append(": ")
                                    .append(body.length() > 80 ? body.substring(0, 80) + "..." : body).append("\n");
                        }
                    }
                }
            }
            return new JSONObject().put("success", true).put("count", msgs.length()).put("messages", msgs)
                    .put("message", msgs.length() == 0 ? "📩 कोई SMS नहीं मिला।" : ("📩 हाल के SMS:\n" + sb.toString().trim()));
        } catch (Exception e) {
            return err("SMS read error: " + e.getMessage());
        }
    }

    public static JSONObject readCallLogs(Context ctx, int limit) {
        try {
            if (ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                return err("Call Log पढ़ने के लिए Permissions में 'Call Log' परमिशन दें।");
            }
            int max = Math.max(1, Math.min(30, limit <= 0 ? 12 : limit));
            JSONArray calls = new JSONArray();
            StringBuilder sb = new StringBuilder();
            try (Cursor c = ctx.getContentResolver().query(
                    CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DURATION, CallLog.Calls.DATE},
                    null, null, CallLog.Calls.DATE + " DESC")) {
                if (c != null) {
                    while (c.moveToNext() && calls.length() < max) {
                        String name = c.getString(0);
                        String num = c.getString(1);
                        int t = c.getInt(2);
                        long dur = c.getLong(3);
                        long dt = c.getLong(4);
                        String tStr = t == CallLog.Calls.MISSED_TYPE ? "missed"
                                : (t == CallLog.Calls.OUTGOING_TYPE ? "outgoing"
                                : (t == CallLog.Calls.REJECTED_TYPE ? "rejected" : "incoming"));
                        calls.put(new JSONObject()
                                .put("name", name == null ? "" : name)
                                .put("number", num == null ? "" : num)
                                .put("type", tStr)
                                .put("durationSec", dur)
                                .put("date", dt));
                        if (calls.length() <= 5) {
                            String who = (name != null && !name.isEmpty()) ? name : (num == null ? "Unknown" : num);
                            sb.append(calls.length()).append(") ").append(who).append(" (").append(tStr).append(", ").append(dur).append("s)\n");
                        }
                    }
                }
            }
            return new JSONObject().put("success", true).put("count", calls.length()).put("calls", calls)
                    .put("message", calls.length() == 0 ? "📞 कोई कॉल लॉग नहीं मिला।" : ("📞 हालिया कॉल्स:\n" + sb.toString().trim()));
        } catch (Exception e) {
            return err("Call log error: " + e.getMessage());
        }
    }

    public static JSONObject getStorageInfoJson(Context ctx) {
        try {
            File dir = Environment.getDataDirectory();
            StatFs sf = new StatFs(dir.getPath());
            long totalBytes = sf.getTotalBytes();
            long availBytes = sf.getAvailableBytes();
            double totalGb = totalBytes / (1024.0 * 1024.0 * 1024.0);
            double availGb = availBytes / (1024.0 * 1024.0 * 1024.0);
            double usedGb = Math.max(0.0, totalGb - availGb);
            return new JSONObject()
                    .put("success", true)
                    .put("totalGb", Math.round(totalGb * 100.0) / 100.0)
                    .put("availableGb", Math.round(availGb * 100.0) / 100.0)
                    .put("usedGb", Math.round(usedGb * 100.0) / 100.0)
                    .put("message", String.format(Locale.US, "💾 फ़ोन स्टोरेज: %.2f GB खाली / %.2f GB कुल (%.2f GB उपयोग में)", availGb, totalGb, usedGb));
        } catch (Exception e) {
            return err("Storage check error: " + e.getMessage());
        }
    }

    public static JSONObject listRecentDownloads(int limit) {
        try {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            JSONArray files = new JSONArray();
            if (dl != null && dl.exists() && dl.isDirectory()) {
                File[] list = dl.listFiles();
                if (list != null) {
                    Arrays.sort(list, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    int max = Math.max(1, Math.min(40, limit <= 0 ? 20 : limit));
                    for (File f : list) {
                        if (files.length() >= max) break;
                        if (f.isFile()) {
                            files.put(new JSONObject()
                                    .put("name", f.getName())
                                    .put("path", f.getAbsolutePath())
                                    .put("sizeKb", Math.round(f.length() / 1024.0))
                                    .put("modifiedMs", f.lastModified()));
                        }
                    }
                }
            }
            return new JSONObject().put("success", true).put("count", files.length()).put("files", files);
        } catch (Exception e) {
            return err("Downloads list error: " + e.getMessage());
        }
    }

    private static JSONObject ok(String msg) {
        JSONObject o = new JSONObject();
        try { o.put("success", true).put("message", msg); } catch (Exception ignored) {}
        return o;
    }

    private static JSONObject err(String msg) {
        JSONObject o = new JSONObject();
        try { o.put("success", false).put("error", msg); } catch (Exception ignored) {}
        return o;
    }
}
