package com.auto2d.studio;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Smart AccessibilityService providing zero-root UI inspection, coordinates-aware tapping
 * (raw pixels OR normalized 0..1000), drag/hold/multi-step game gestures, Android 11+ screenshot
 * capture for Vision AI game playing, and search/typing automation for Jarvis.
 */
public class JarvisAccessibilityService extends AccessibilityService {

    public static class ScreenShotData {
        public final boolean success;
        public final String error;
        public final byte[] jpegBytes;
        public final int screenWidth;
        public final int screenHeight;
        public final int scaledWidth;
        public final int scaledHeight;
        public final int maxDim;

        private ScreenShotData(boolean success, String error, byte[] jpegBytes,
                               int screenWidth, int screenHeight, int scaledWidth, int scaledHeight, int maxDim) {
            this.success = success;
            this.error = error;
            this.jpegBytes = jpegBytes;
            this.screenWidth = screenWidth;
            this.screenHeight = screenHeight;
            this.scaledWidth = scaledWidth;
            this.scaledHeight = scaledHeight;
            this.maxDim = maxDim;
        }

        public static ScreenShotData ok(byte[] jpg, int sw, int sh, int w, int h, int maxDim) {
            return new ScreenShotData(true, "", jpg, sw, sh, w, h, maxDim);
        }

        public static ScreenShotData fail(String err) {
            return new ScreenShotData(false, err == null ? "Screenshot failed" : err, null, 0, 0, 0, 0, 0);
        }
    }

    private static volatile JarvisAccessibilityService instance;
    private volatile ExecutorService screenshotExecutor;
    private final Object executorLock = new Object();
    private final Object shotLock = new Object();
    private ScreenShotData cachedShot;
    private long cachedShotAt = 0L;

    private static final String[][] BILINGUAL_ALIASES = {
        {"search", "खोजें", "सर्च", "ढूंढें", "search youtube", "search google", "type a message", "ask meta ai", "search_tab"},
        {"send", "भेजें", "post", "submit", "go"},
        {"back", "वापस", "पीछे", "navigate up"},
        {"close", "बंद", "dismiss", "cancel", "रद्द"},
        {"play", "चलाएं", "चलाएँ", "watch", "resume"},
        {"pause", "रोकें", "stop"},
        {"next", "आगे", "skip", "स्किप"},
        {"settings", "सेटिंग्स", "preferences", "privacy"},
        {"call", "कॉल", "dial"},
        {"download", "डाउनलोड", "save", "सेव"},
        {"profile", "account", "my account", "you", "me", "avatar", "प्रोफ़ाइल", "अकाउंट", "खाता", "profile_tab", "tab_profile"},
        {"switch account", "switch accounts", "change account", "add account", "accounts center", "accounts", "अकाउंट बदलें", "दूसरा अकाउंट", "स्विच अकाउंट", "account_switcher"},
        {"menu", "more", "options", "more options", "hamburger", "मेनू", "विकल्प", "और"},
        {"home", "feed", "होम", "फ़ीड", "feed_tab"},
        {"reels", "shorts", "video", "videos", "रील्स", "शॉर्ट्स", "clips_tab"},
        {"messages", "message", "dm", "chat", "inbox", "direct", "मैसेज", "चैट", "direct_inbox"},
        {"notifications", "activity", "alerts", "नोटिफ़िकेशन", "news_tab"},
        {"create", "new post", "upload", "पॉस्ट", "नया", "creation_tab"},
        {"like", "heart", "पसंद", "लाइक"},
        {"comment", "comments", "कमेंट", "टिप्पणी"},
        {"share", "शेयर", "forward"},
        {"follow", "subscribe", "फ़ॉलो", "सब्सक्राइब"},
        {"allow", "ok", "confirm", "continue", "done", "अनुमति दें", "ठीक है", "जारी रखें", "कन्फ़र्म"},
        {"cart", "bag", "checkout", "buy", "order", "कार्ट", "ऑर्डर", "खरीदें"},
        {"delete", "remove", "clear", "हटाएँ", "डिलीट"},
        {"edit", "rename", "संपादित"}
    };

    private volatile String lastBankNotifiedPkg = "";
    private volatile long lastBankNotifiedAt = 0L;
    private volatile int cachedRealW = 0;
    private volatile int cachedRealH = 0;
    private volatile int cachedOrientation = -1;
    private volatile float lastTapX = -1f;
    private volatile float lastTapY = -1f;
    private volatile long lastTapAtMs = 0L;
    private volatile String lastTargetLabel = "";
    private final Object shooterLock = new Object();
    private GestureDescription.StrokeDescription heldJoyStroke = null;
    private float heldJoyX = -1f;
    private float heldJoyY = -1f;

    public static JarvisAccessibilityService getInstance() { return instance; }
    public static boolean isServiceEnabled() { return instance != null; }

    public static boolean isSystemAccessibilityActive(Context ctx) {
        if (instance != null) return true;
        if (ctx == null) return false;
        try {
            AccessibilityManager am = (AccessibilityManager) ctx.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am == null || !am.isEnabled()) return false;
            String selfPkg = ctx.getPackageName();
            try {
                String enabledList = android.provider.Settings.Secure.getString(
                        ctx.getContentResolver(),
                        android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                if (enabledList != null && enabledList.contains(selfPkg)) {
                    return true;
                }
            } catch (Throwable ignored) {}
            List<AccessibilityServiceInfo> list = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            if (list != null) {
                for (AccessibilityServiceInfo info : list) {
                    if (info != null && info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null) {
                        if (selfPkg.equals(info.getResolveInfo().serviceInfo.packageName)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static JSONArray getOtherEnabledAccessibilityServices(Context ctx) {
        JSONArray out = new JSONArray();
        if (ctx == null) return out;
        try {
            AccessibilityManager am = (AccessibilityManager) ctx.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am == null) return out;
            String selfPkg = ctx.getPackageName();
            PackageManager pm = ctx.getPackageManager();
            List<AccessibilityServiceInfo> list = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            if (list != null) {
                for (AccessibilityServiceInfo info : list) {
                    if (info == null || info.getResolveInfo() == null || info.getResolveInfo().serviceInfo == null) continue;
                    ServiceInfo si = info.getResolveInfo().serviceInfo;
                    String pkg = si.packageName == null ? "" : si.packageName;
                    if (pkg.isEmpty() || selfPkg.equals(pkg)) continue;
                    String label = pkg;
                    try {
                        CharSequence l = info.getResolveInfo().loadLabel(pm);
                        if (l != null && !l.toString().trim().isEmpty()) label = l.toString().trim();
                    } catch (Throwable ignored) {}
                    out.put(new JSONObject().put("packageName", pkg).put("label", label));
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static List<String> getOtherEnabledAccessibilityServiceLabels(Context ctx) {
        List<String> labels = new ArrayList<>();
        JSONArray arr = getOtherEnabledAccessibilityServices(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj != null) labels.add(obj.optString("label", obj.optString("packageName", "")));
        }
        return labels;
    }

    public static boolean disableForBankMode() {
        JarvisAccessibilityService s = instance;
        if (s != null) {
            try {
                s.disableSelf();
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    public static boolean isBankingOrPaymentPackage(String rawPkg) {
        if (rawPkg == null) return false;
        String p = rawPkg.trim().toLowerCase(Locale.US);
        if (p.isEmpty() || "com.example.jarvis".equals(p)
                || p.startsWith("com.android.") || p.startsWith("com.samsung.")
                || p.startsWith("com.sec.") || p.startsWith("com.google.android.gms")
                || p.startsWith("com.google.android.gsf") || p.startsWith("com.google.android.inputmethod")) {
            return false;
        }
        String[] known = {
                "net.one97.paytm", "com.paytm", "com.paytmmoney", "com.phonepe", "com.google.android.apps.nbu.paisa",
                "in.org.npci", "org.npci", "com.npci", "com.sbi.", "com.snapwork.hdfc", "com.hdfc", "com.enstage.wibmo.hdfc",
                "com.csam.icici", "com.icicibank", "com.axis.", "com.msf.kbank", "com.kotak",
                "com.dreamplug.androidapp", "com.bharatpe", "com.mobikwik", "com.freecharge", "com.naviapp",
                "com.fampay", "money.super.", "com.indusind", "com.bankofbaroda", "com.fss.pnb",
                "com.canarabank", "com.idfcfirstbank", "com.rblbank", "com.yesbank", "com.fedmobile",
                "com.slice", "money.jupiter", "com.epifi", "com.bajajfinserv",
                "com.whatsapp.payments", "com.finnovate", "com.groww", "com.zerodha"
        };
        for (String k : known) {
            if (p.contains(k)) return true;
        }
        return (p.contains("paytm") || p.contains("phonepe") || p.contains("bhim")
                || p.contains("yono") || p.contains("hdfc") || p.contains("icici")
                || p.contains("kotak") || p.contains("upipay") || p.contains("netbank"));
    }

    public static boolean isBankingOrPaymentEvent(String rawPkg, String rawClass) {
        if (isBankingOrPaymentPackage(rawPkg)) return true;
        if (rawClass == null) return false;
        String c = rawClass.trim().toLowerCase(Locale.US);
        return c.contains("org.npci") || c.contains("pinactivity") || c.contains("getcredential")
                || c.contains("upipin") || c.contains("upi_pin") || c.contains("paytmgateway")
                || c.contains("paymentsactivity") || c.contains("paymentspage");
    }

    private static boolean isKeyboardOrSystemNoise(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        String p = pkg.toLowerCase(Locale.US);
        return p.contains("inputmethod") || p.contains("honeyboard") || p.contains("gboard")
                || p.contains("swiftkey") || "com.android.systemui".equals(p);
    }

    @Override
    protected void onServiceConnected() {
        try {
            super.onServiceConnected();
            instance = this;
            StudioPrefs prefs = new StudioPrefs(this);
            prefs.setKeepAccessibilityAutoOn(true);
            getScreenshotExecutor();
            refreshCachedScreenSize();
        } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        try {
            super.onConfigurationChanged(newConfig);
            cachedOrientation = newConfig != null ? newConfig.orientation : -1;
            refreshCachedScreenSize();
            resetShooterContinuation();
        } catch (Throwable ignored) {}
    }

    private void refreshCachedScreenSize() {
        DisplayMetrics dm = new DisplayMetrics();
        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            Display d = wm != null ? wm.getDefaultDisplay() : null;
            if (d != null) {
                d.getRealMetrics(dm);
                if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                    cachedRealW = dm.widthPixels;
                    cachedRealH = dm.heightPixels;
                    cachedOrientation = getResources().getConfiguration().orientation;
                    return;
                }
            }
        } catch (Exception ignored) {}
        dm = getResources().getDisplayMetrics();
        cachedRealW = Math.max(1, dm.widthPixels);
        cachedRealH = Math.max(1, dm.heightPixels);
        cachedOrientation = getResources().getConfiguration().orientation;
    }

    private ExecutorService getScreenshotExecutor() {
        synchronized (executorLock) {
            if (screenshotExecutor == null || screenshotExecutor.isShutdown() || screenshotExecutor.isTerminated()) {
                screenshotExecutor = Executors.newSingleThreadExecutor();
            }
            return screenshotExecutor;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event == null) return;
            int et = event.getEventType();
            if (et != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && et != AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                return;
            }
            String pkg = "";
            CharSequence pkgCs = event.getPackageName();
            if (pkgCs != null) pkg = pkgCs.toString().trim();
            if (pkg.isEmpty()) {
                AccessibilityNodeInfo root = null;
                try {
                    root = getRootInActiveWindow();
                    if (root != null && root.getPackageName() != null) {
                        pkg = root.getPackageName().toString().trim();
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (root != null) {
                        try { root.recycle(); } catch (Throwable ignored) {}
                    }
                }
            }
            String cls = event.getClassName() != null ? event.getClassName().toString().trim() : "";
            if (pkg.isEmpty() || "com.example.jarvis".equals(pkg) || isKeyboardOrSystemNoise(pkg)) return;

            if (isBankingOrPaymentEvent(pkg, cls)) {
                JarvisForegroundService.onBankAppForegrounded(pkg, true);
                boolean autoShield = new StudioPrefs(this).isAutoBankShieldEnabled();
                if (autoShield) {
                    long now = System.currentTimeMillis();
                    if (!pkg.equals(lastBankNotifiedPkg) || (now - lastBankNotifiedAt) > 1500L) {
                        lastBankNotifiedPkg = pkg;
                        lastBankNotifiedAt = now;
                        JarvisForegroundService.onAutoBankShieldTriggered(pkg);
                    }
                    // Immediately disable self so Android tears down Accessibility even before FGS finishes
                    try { disableSelf(); } catch (Throwable ignored) {}
                }
            } else if (et == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                JarvisForegroundService.onBankAppForegrounded(pkg, false);
            }
        } catch (Throwable ignored) {}
    }

    @Override public void onInterrupt() {}

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        try {
            if (instance == this) instance = null;
            resetShooterContinuation();
            synchronized (executorLock) {
                if (screenshotExecutor != null) {
                    try { screenshotExecutor.shutdownNow(); } catch (Throwable ignored) {}
                    screenshotExecutor = null;
                }
            }
            return super.onUnbind(intent);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public int[] getRealScreenSize() {
        int curOrient = -1;
        try { curOrient = getResources().getConfiguration().orientation; } catch (Exception ignored) {}
        if (cachedRealW <= 0 || cachedRealH <= 0 || (curOrient != -1 && curOrient != cachedOrientation)) {
            refreshCachedScreenSize();
        }
        return new int[]{Math.max(1, cachedRealW), Math.max(1, cachedRealH)};
    }

    public ScreenShotData captureScreenshotJpeg(int maxDim, int quality) {
        if (Build.VERSION.SDK_INT < 30) {
            return ScreenShotData.fail("स्क्रीन-विज़न गेमिंग के लिए Android 11 या उससे नया वर्ज़न आवश्यक है।");
        }
        int boundDim = Math.max(360, Math.min(1280, maxDim));
        int boundQual = Math.max(40, Math.min(92, quality));
        synchronized (shotLock) {
            long now = System.currentTimeMillis();
            if (cachedShot != null && cachedShot.success && cachedShot.maxDim == boundDim && (now - cachedShotAt) < 750L) {
                return cachedShot;
            }
        }

        ScreenShotData shot = takeScreenshotInternal(boundDim, boundQual, true);
        if (shot.success) {
            synchronized (shotLock) {
                cachedShot = shot;
                cachedShotAt = System.currentTimeMillis();
            }
        }
        return shot;
    }

    private ScreenShotData takeScreenshotInternal(int maxDim, int quality, boolean allowRetry) {
        if (Build.VERSION.SDK_INT < 30) return ScreenShotData.fail("Requires Android 11+");
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<ScreenShotData> outRef = new AtomicReference<>();
        AtomicInteger errCodeRef = new AtomicInteger(-1);

        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getScreenshotExecutor(), new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult result) {
                    HardwareBuffer hb = null;
                    Bitmap hwBmp = null;
                    Bitmap swBmp = null;
                    Bitmap scaled = null;
                    try {
                        hb = result.getHardwareBuffer();
                        ColorSpace cs = result.getColorSpace();
                        if (hb == null) {
                            outRef.set(ScreenShotData.fail("Empty HardwareBuffer from screenshot"));
                            return;
                        }
                        hwBmp = Bitmap.wrapHardwareBuffer(hb, cs);
                        if (hwBmp == null) {
                            outRef.set(ScreenShotData.fail("Failed to wrap screenshot buffer"));
                            return;
                        }
                        swBmp = hwBmp.copy(Bitmap.Config.ARGB_8888, false);
                        if (swBmp == null) {
                            outRef.set(ScreenShotData.fail("Failed to copy screenshot bitmap"));
                            return;
                        }
                        int fullW = swBmp.getWidth();
                        int fullH = swBmp.getHeight();
                        int targetW = fullW;
                        int targetH = fullH;
                        int longest = Math.max(fullW, fullH);
                        Bitmap toCompress = swBmp;
                        if (longest > maxDim && longest > 0) {
                            float ratio = maxDim / (float) longest;
                            targetW = Math.max(1, Math.round(fullW * ratio));
                            targetH = Math.max(1, Math.round(fullH * ratio));
                            scaled = Bitmap.createScaledBitmap(swBmp, targetW, targetH, true);
                            toCompress = scaled;
                        }
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        toCompress.compress(Bitmap.CompressFormat.JPEG, quality, bos);
                        outRef.set(ScreenShotData.ok(bos.toByteArray(), fullW, fullH, targetW, targetH, maxDim));
                    } catch (Throwable t) {
                        outRef.set(ScreenShotData.fail("Screenshot decode error: " + t.getMessage()));
                    } finally {
                        if (scaled != null && !scaled.isRecycled()) scaled.recycle();
                        if (swBmp != null && !swBmp.isRecycled()) swBmp.recycle();
                        if (hwBmp != null && !hwBmp.isRecycled()) hwBmp.recycle();
                        if (hb != null) {
                            try { if (!hb.isClosed()) hb.close(); } catch (Exception ignored) {}
                        }
                    }
                    latch.countDown();
                }

                @Override
                public void onFailure(int errorCode) {
                    errCodeRef.set(errorCode);
                    outRef.set(ScreenShotData.fail("takeScreenshot failed (code " + errorCode + ")"));
                    latch.countDown();
                }
            });
        } catch (Throwable t) {
            return ScreenShotData.fail("takeScreenshot exception: " + t.getMessage());
        }

        try {
            if (!latch.await(3000, TimeUnit.MILLISECONDS)) {
                return ScreenShotData.fail("Screenshot timed out");
            }
        } catch (InterruptedException ignored) {
            return ScreenShotData.fail("Screenshot interrupted");
        }

        ScreenShotData res = outRef.get();
        if ((res == null || !res.success) && allowRetry && errCodeRef.get() == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
            try { Thread.sleep(580); } catch (InterruptedException ignored) {}
            return takeScreenshotInternal(maxDim, quality, false);
        }
        return res != null ? res : ScreenShotData.fail("Screenshot unknown failure");
    }

    public String readCompactScreenSummary(int maxItems) {
        JSONObject scr = readScreen(Math.max(55, maxItems * 2));
        if (!scr.optBoolean("success", false)) return "स्क्रीन पढ़ी नहीं जा सकी।";
        String pkg = scr.optString("packageName", "");
        int[] dims = getRealScreenSize();
        int sw = Math.max(1, dims[0]);
        int sh = Math.max(1, dims[1]);
        JSONArray nodes = scr.optJSONArray("nodes");
        StringBuilder sb = new StringBuilder("ऐप: " + pkg + " (" + sw + "x" + sh + ")\n");
        int printed = 0;
        if (nodes != null) {
            for (int i = 0; i < nodes.length() && printed < maxItems; i++) {
                JSONObject o = nodes.optJSONObject(i);
                if (o == null) continue;
                String t = o.optString("text", o.optString("desc", "")).trim();
                String rawId = o.optString("id", "").trim();
                String shortId = rawId.contains(":id/") ? rawId.substring(rawId.indexOf(":id/") + 4) : rawId;
                boolean ed = o.optBoolean("editable", false);
                boolean cl = o.optBoolean("clickable", false);
                boolean lc = o.optBoolean("longClickable", false);
                if (t.isEmpty() && !ed && !cl && !lc) continue;
                int bw = o.optInt("w", 0);
                int bh = o.optInt("h", 0);
                int cy = o.optInt("cy", 0);
                String posTag = cy < (sh * 0.25) ? "[TOP]" : (cy > (sh * 0.78) ? "[BOT]" : "");
                String sizeTag = bw >= (sw * 0.55) ? "[WIDE_FULL]" : "";
                String longTag = lc ? "[LONG]" : "";
                String idTag = (!shortId.isEmpty() && t.isEmpty()) ? (" [id:" + shortId + "]") : "";
                String tag = ed ? "[EDIT]" : ((cl || lc) ? "[BTN]" : "[TXT]");
                sb.append("• ").append(tag).append(posTag).append(sizeTag).append(longTag).append(" ")
                  .append(t.isEmpty() ? (ed ? "(Input Box)" : "(Clickable " + bw + "x" + bh + ")") : t)
                  .append(idTag)
                  .append(" @(").append(o.optInt("cx")).append(",").append(cy).append(")\n");
                printed++;
            }
        }
        return sb.toString().trim();
    }

    public JSONObject readScreen(int maxNodes) {
        JSONObject result = new JSONObject();
        try {
            List<AccessibilityNodeInfo> roots = new ArrayList<>();
            AccessibilityNodeInfo activeRoot = getRootInActiveWindow();
            if (activeRoot != null) roots.add(activeRoot);

            try {
                List<AccessibilityWindowInfo> wins = getWindows();
                if (wins != null) {
                    // Prioritize SystemUI shade/Quick Settings & overlay dialogs when present
                    for (AccessibilityWindowInfo w : wins) {
                        if (w == null) continue;
                        AccessibilityNodeInfo wr = w.getRoot();
                        if (wr == null) continue;
                        String wp = wr.getPackageName() != null ? wr.getPackageName().toString() : "";
                        if (w.getType() == AccessibilityWindowInfo.TYPE_SYSTEM || "com.android.systemui".equals(wp)) {
                            if (!roots.contains(wr)) roots.add(0, wr);
                        } else if (!roots.contains(wr)) {
                            roots.add(wr);
                        }
                    }
                }
            } catch (Exception ignored) {}

            if (roots.isEmpty()) {
                result.put("success", false);
                result.put("error", "No active window root available.");
                return result;
            }

            AccessibilityNodeInfo primary = roots.get(0);
            result.put("success", true);
            result.put("packageName", primary.getPackageName() != null ? primary.getPackageName().toString() : "unknown");

            JSONArray nodes = new JSONArray();
            Queue<AccessibilityNodeInfo> queue = new ArrayDeque<>(roots);

            int index = 0;
            while (!queue.isEmpty() && nodes.length() < maxNodes) {
                AccessibilityNodeInfo node = queue.poll();
                if (node == null) continue;

                CharSequence textCs = node.getText();
                CharSequence descCs = node.getContentDescription();
                String text = textCs != null ? textCs.toString().trim() : "";
                String desc = descCs != null ? descCs.toString().trim() : "";
                if (text.isEmpty() && Build.VERSION.SDK_INT >= 26 && node.getHintText() != null) {
                    text = node.getHintText().toString().trim();
                }
                if (text.isEmpty() && desc.isEmpty() && (node.isClickable() || node.isLongClickable()) && node.getChildCount() > 0) {
                    desc = extractDescendantLabel(node, 0);
                }
                String state = "";
                if (Build.VERSION.SDK_INT >= 30) {
                    CharSequence stCs = node.getStateDescription();
                    if (stCs != null) state = stCs.toString().trim();
                }
                String viewId = node.getViewIdResourceName() != null ? node.getViewIdResourceName() : "";
                boolean interesting = !text.isEmpty() || !desc.isEmpty() || !state.isEmpty()
                        || node.isClickable() || node.isLongClickable() || node.isCheckable() || node.isEditable() || node.isScrollable();

                if (interesting && node.isVisibleToUser()) {
                    Rect bounds = new Rect();
                    node.getBoundsInScreen(bounds);
                    if (bounds.width() > 4 && bounds.height() > 4) {
                        JSONObject item = new JSONObject();
                        item.put("idx", index++);
                        if (!text.isEmpty()) item.put("text", text.length() > 260 ? text.substring(0, 260) : text);
                        if (!desc.isEmpty()) item.put("desc", desc.length() > 260 ? desc.substring(0, 260) : desc);
                        if (!state.isEmpty()) item.put("state", state.length() > 60 ? state.substring(0, 60) : state);
                        if (!viewId.isEmpty()) item.put("id", viewId);
                        if (node.isClickable()) item.put("clickable", true);
                        if (node.isLongClickable()) item.put("longClickable", true);
                        if (node.isCheckable()) {
                            item.put("checkable", true);
                            item.put("checked", node.isChecked());
                        }
                        if (node.isEditable()) item.put("editable", true);
                        if (node.isScrollable()) item.put("scrollable", true);
                        item.put("cx", bounds.centerX());
                        item.put("cy", bounds.centerY());
                        item.put("w", bounds.width());
                        item.put("h", bounds.height());
                        item.put("top", bounds.top);
                        nodes.put(item);
                    }
                }

                for (int i = 0; i < node.getChildCount(); i++) {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) queue.add(child);
                }
            }
            result.put("nodeCount", nodes.length());
            result.put("nodes", nodes);
        } catch (Exception e) {
            try { result.put("success", false); result.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return result;
    }

    public JSONObject performAction(JSONObject args) {
        JSONObject res = new JSONObject();
        try {
            String action = args.optString("action", "").toLowerCase(Locale.US);
            switch (action) {
                case "global_action": return handleGlobalAction(args.optString("globalAction", ""));
                case "tap": return handleTap(args, false);
                case "long_press": return handleTap(args, true);
                case "hold": return handleHold(args);
                case "drag": return handleSwipe(args, true);
                case "swipe":
                case "scroll": return handleSwipe(args, false);
                case "sequence":
                case "multi_tap": return handleSequence(args);
                case "multi_touch":
                case "simultaneous": return handleMultiTouch(args);
                case "screenshot":
                case "capture_screenshot": return handleCaptureScreenshot(args);
                case "type":
                case "type_text": return handleTypeText(args);
                case "search_on_screen": return handleSearchOnScreen(args);
                case "press_enter": return handlePressEnter();
                default:
                    res.put("success", false);
                    res.put("error", "Unknown ui_action: " + action);
                    return res;
            }
        } catch (Exception e) {
            try { res.put("success", false); res.put("error", e.getMessage()); } catch (Exception ignored) {}
            return res;
        }
    }

    private JSONObject handleGlobalAction(String actionName) throws Exception {
        int code;
        switch (actionName) {
            case "back": code = GLOBAL_ACTION_BACK; break;
            case "home": code = GLOBAL_ACTION_HOME; break;
            case "recents": code = GLOBAL_ACTION_RECENTS; break;
            case "notifications": code = GLOBAL_ACTION_NOTIFICATIONS; break;
            case "quick_settings": code = GLOBAL_ACTION_QUICK_SETTINGS; break;
            case "power_dialog": code = GLOBAL_ACTION_POWER_DIALOG; break;
            case "screenshot":
                if (Build.VERSION.SDK_INT >= 28) code = GLOBAL_ACTION_TAKE_SCREENSHOT;
                else return errorJson("Screenshot requires Android 9+.");
                break;
            default:
                return errorJson("Unknown globalAction: " + actionName);
        }
        boolean ok = performGlobalAction(code);
        return resultJson(ok, ok ? "Performed: " + actionName : "Failed: " + actionName);
    }

    private float[] resolvePoint(JSONObject args, String rawX, String normX, String rawY, String normY, int[] dims) {
        int w = Math.max(10, dims[0]);
        int h = Math.max(10, dims[1]);
        boolean normalized = args.optBoolean("normalized", false);
        double vx = -1, vy = -1;
        boolean usedNorm = false;

        if (args.has(normX) && args.has(normY)) {
            vx = args.optDouble(normX, -1);
            vy = args.optDouble(normY, -1);
            usedNorm = true;
        } else if (args.has(rawX) && args.has(rawY)) {
            vx = args.optDouble(rawX, -1);
            vy = args.optDouble(rawY, -1);
            usedNorm = normalized;
        }
        if (vx < 0 || vy < 0) return null;

        float px = usedNorm ? (float) ((Math.max(0.0, Math.min(1000.0, vx)) / 1000.0) * w) : (float) vx;
        float py = usedNorm ? (float) ((Math.max(0.0, Math.min(1000.0, vy)) / 1000.0) * h) : (float) vy;
        px = Math.max(2f, Math.min(w - 3f, px));
        py = Math.max(2f, Math.min(h - 3f, py));
        return new float[]{px, py};
    }

    private void rememberTapContext(float x, float y, String label) {
        lastTapX = x;
        lastTapY = y;
        lastTapAtMs = System.currentTimeMillis();
        if (label != null && !label.trim().isEmpty()) {
            lastTargetLabel = label.trim();
        }
    }

    private JSONObject handleTap(JSONObject args, boolean longPress) throws Exception {
        int[] dims = getRealScreenSize();
        float[] pt = resolvePoint(args, "x", "nx", "y", "ny", dims);
        if (pt != null) {
            long dur = args.has("durationMs") ? Math.max(40, Math.min(3500, args.optInt("durationMs", 65))) : (longPress ? 850 : 65);
            boolean ok = dispatchTapGesture(pt[0], pt[1], dur);
            if (ok) rememberTapContext(pt[0], pt[1], args.optString("text", args.optString("target", "")));
            return resultJson(ok, (longPress ? "Long pressed" : "Tapped") + " (" + Math.round(pt[0]) + "," + Math.round(pt[1]) + ")");
        }
        String text = args.optString("text", args.optString("target", "")).trim();
        String viewId = args.optString("viewId", "").trim();

        AccessibilityNodeInfo target = findNode(text, viewId, false, longPress);
        if (target == null) {
            int ordinal = parseOrdinalIndex(text);
            if (ordinal >= 0) {
                target = findNthContentClickable(ordinal);
            }
        }
        if (target == null) return errorJson("स्क्रीन पर नहीं मिला: " + text + viewId);

        AccessibilityNodeInfo clickable = findClickableAncestor(target, longPress);
        Rect bounds = new Rect();
        (clickable != null ? clickable : target).getBoundsInScreen(bounds);
        String pkg = target.getPackageName() != null ? target.getPackageName().toString() : "";
        String cls = target.getClassName() != null ? target.getClassName().toString() : "";
        boolean isWebOrSelf = "com.example.jarvis".equals(pkg) || cls.contains("WebView")
                || (clickable != null && clickable.getClassName() != null && clickable.getClassName().toString().contains("WebView"));

        long pressDur = args.has("durationMs") ? Math.max(150, Math.min(3500, args.optInt("durationMs", 850))) : 850;
        boolean clicked = false;
        if ((longPress || isWebOrSelf) && bounds.width() > 2 && bounds.height() > 2) {
            // Physical gesture touch ensures Instagram/Compose/WebView long-press & buttons always trigger reliably
            clicked = dispatchTapGesture(bounds.centerX(), bounds.centerY(), longPress ? pressDur : 65);
        }
        if (!clicked && clickable != null) {
            clicked = clickable.performAction(
                    longPress ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK);
        }
        if (!clicked) {
            target.getBoundsInScreen(bounds);
            if (bounds.width() <= 2 || bounds.height() <= 2) {
                (clickable != null ? clickable : target).getBoundsInScreen(bounds);
            }
            clicked = dispatchTapGesture(bounds.centerX(), bounds.centerY(), longPress ? pressDur : 65);
        }
        if (clicked) {
            rememberTapContext(bounds.centerX(), bounds.centerY(), !text.isEmpty() ? text : viewId);
        }
        return resultJson(clicked, (longPress ? "Long pressed: " : "Tapped: ") + (!text.isEmpty() ? text : viewId)
                + " (" + bounds.centerX() + "," + bounds.centerY() + ")");
    }

    private JSONObject handleHold(JSONObject args) throws Exception {
        int[] dims = getRealScreenSize();
        float[] pt = resolvePoint(args, "x", "nx", "y", "ny", dims);
        long dur = Math.max(150, Math.min(3500, args.optInt("durationMs", 850)));
        if (pt != null) {
            boolean ok = dispatchTapGesture(pt[0], pt[1], dur);
            if (ok) rememberTapContext(pt[0], pt[1], args.optString("text", args.optString("target", "")));
            return resultJson(ok, "Held (" + Math.round(pt[0]) + "," + Math.round(pt[1]) + ") for " + dur + "ms");
        }
        String text = args.optString("text", args.optString("target", "")).trim();
        String viewId = args.optString("viewId", "").trim();
        if (!text.isEmpty() || !viewId.isEmpty()) {
            return handleTap(args, true);
        }
        if (lastTapX >= 0f && lastTapY >= 0f && (System.currentTimeMillis() - lastTapAtMs) < 120000L) {
            boolean ok = dispatchTapGesture(lastTapX, lastTapY, dur);
            return resultJson(ok, "Held last target" + (lastTargetLabel.isEmpty() ? "" : (" (" + lastTargetLabel + ")"))
                    + " at (" + Math.round(lastTapX) + "," + Math.round(lastTapY) + ") for " + dur + "ms");
        }
        return errorJson("__NEED_VISUAL_RESOLVE__");
    }

    private JSONObject handleSwipe(JSONObject args, boolean isDrag) throws Exception {
        int[] dims = getRealScreenSize();
        int w = dims[0];
        int h = dims[1];
        int duration = Math.max(60, Math.min(2500, args.optInt("durationMs", isDrag ? 260 : 280)));

        float[] p1 = resolvePoint(args, "x", "nx", "y", "ny", dims);
        float[] p2 = resolvePoint(args, "x2", "nx2", "y2", "ny2", dims);

        float x1, y1, x2, y2;
        if (p1 != null && p2 != null) {
            x1 = p1[0]; y1 = p1[1];
            x2 = p2[0]; y2 = p2[1];
        } else {
            String dir = args.optString("direction", "up").toLowerCase(Locale.US);
            x1 = w * 0.5f; x2 = w * 0.5f; y1 = h * 0.5f; y2 = h * 0.5f;
            if ("up".equals(dir)) { y1 = h * 0.72f; y2 = h * 0.25f; }
            else if ("down".equals(dir)) { y1 = h * 0.28f; y2 = h * 0.75f; }
            else if ("left".equals(dir)) { x1 = w * 0.82f; x2 = w * 0.18f; }
            else if ("right".equals(dir)) { x1 = w * 0.18f; x2 = w * 0.82f; }
            else return errorJson((isDrag ? "drag" : "swipe") + " के लिए coordinates या direction आवश्यक है");
        }
        boolean ok = dispatchSwipeGesture(x1, y1, x2, y2, duration);
        return resultJson(ok, (isDrag ? "Dragged (" : "Swiped (") + Math.round(x1) + "," + Math.round(y1) + ")->(" + Math.round(x2) + "," + Math.round(y2) + ")");
    }

    private JSONObject handleSequence(JSONObject args) throws Exception {
        JSONArray steps = args.optJSONArray("steps");
        if (steps == null || steps.length() == 0) return errorJson("sequence steps empty");
        int count = Math.min(12, steps.length());
        int okCount = 0;
        for (int i = 0; i < count; i++) {
            JSONObject st = steps.optJSONObject(i);
            if (st == null) continue;
            String act = st.optString("type", st.optString("action", "tap")).toLowerCase(Locale.US);
            if ("wait".equals(act)) {
                try { Thread.sleep(Math.max(50, Math.min(2000, st.optInt("durationMs", st.optInt("waitMs", 300))))); } catch (InterruptedException ignored) {}
                okCount++;
                continue;
            }
            if (!st.has("action")) st.put("action", act);
            JSONObject r = performAction(st);
            if (r.optBoolean("success", false)) okCount++;
            int pauseMs = st.optInt("delayAfterMs", 140);
            if (i + 1 < count && pauseMs > 0) {
                try { Thread.sleep(Math.min(1500, pauseMs)); } catch (InterruptedException ignored) {}
            }
        }
        return resultJson(okCount > 0, "Executed " + okCount + "/" + count + " steps");
    }

    private JSONObject handleMultiTouch(JSONObject args) throws Exception {
        JSONArray strokesArr = args.optJSONArray("strokes");
        if (strokesArr == null || strokesArr.length() == 0) {
            return errorJson("multi_touch requires non-empty strokes array");
        }
        int[] dims = getRealScreenSize();
        List<GestureDescription.StrokeDescription> strokes = new ArrayList<>();
        long maxEnd = 0;
        int count = Math.min(5, strokesArr.length());
        for (int i = 0; i < count; i++) {
            JSONObject st = strokesArr.optJSONObject(i);
            if (st == null) continue;
            JSONObject stCopy = new JSONObject(st.toString());
            if (!stCopy.has("normalized") && (stCopy.has("nx") || stCopy.has("nx2"))) {
                stCopy.put("normalized", true);
            }
            float[] p1 = resolvePoint(stCopy, "x", "nx", "y", "ny", dims);
            if (p1 == null) continue;
            float[] p2 = resolvePoint(stCopy, "x2", "nx2", "y2", "ny2", dims);
            Path path = new Path();
            path.moveTo(p1[0], p1[1]);
            if (p2 != null) path.lineTo(p2[0], p2[1]);
            long startMs = Math.max(0L, Math.min(2000L, stCopy.optLong("startMs", 0L)));
            long durMs = Math.max(40L, Math.min(3500L, stCopy.optLong("durationMs", 450L)));
            strokes.add(new GestureDescription.StrokeDescription(path, startMs, durMs));
            if (startMs + durMs > maxEnd) maxEnd = startMs + durMs;
        }
        if (strokes.isEmpty()) return errorJson("multi_touch had no valid coordinates");
        boolean ok = executeStrokes(strokes, maxEnd);
        return resultJson(ok, "MultiTouch (" + strokes.size() + " fingers)");
    }

    private JSONObject handleCaptureScreenshot(JSONObject args) throws Exception {
        int maxDim = args.optInt("maxDim", 720);
        int quality = args.optInt("quality", 68);
        ScreenShotData shot = captureScreenshotJpeg(maxDim, quality);
        JSONObject res = new JSONObject();
        res.put("success", shot.success);
        if (!shot.success) {
            res.put("error", shot.error);
            return res;
        }
        res.put("width", shot.screenWidth);
        res.put("height", shot.screenHeight);
        res.put("scaledWidth", shot.scaledWidth);
        res.put("scaledHeight", shot.scaledHeight);
        if (args.optBoolean("includeBase64", true)) {
            res.put("mimeType", "image/jpeg");
            res.put("base64Jpeg", Base64.encodeToString(shot.jpegBytes, Base64.NO_WRAP));
        }
        return res;
    }

    private JSONObject handleSearchOnScreen(JSONObject args) throws Exception {
        JSONObject copy = new JSONObject(args.toString());
        if (copy.optString("targetText", "").isEmpty() && copy.optString("target", "").isEmpty()) {
            copy.put("targetText", "search");
        }
        if (!copy.has("submit")) copy.put("submit", true);
        return handleTypeText(copy);
    }

    private JSONObject handlePressEnter() throws Exception {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return errorJson("No active window.");
        AccessibilityNodeInfo input = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (input == null) input = findFirstEditable(root);
        boolean ok = performEnterOrSubmit(input);
        return resultJson(ok, ok ? "Pressed Search/Enter." : "Submit control not found.");
    }

    private JSONObject handleTypeText(JSONObject args) throws Exception {
        String textToType = args.optString("text", "");
        String targetText = args.optString("targetText", args.optString("target", "")).trim();
        String viewId = args.optString("viewId", "").trim();
        boolean submit = args.optBoolean("submit", false);

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return errorJson("No active window.");

        AccessibilityNodeInfo inputNode = null;
        if (!targetText.isEmpty() || !viewId.isEmpty()) inputNode = findNode(targetText, viewId, true);
        if (inputNode == null || !inputNode.isEditable()) inputNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (inputNode == null || !inputNode.isEditable()) inputNode = findFirstEditable(root);

        // Many apps (YouTube, Chrome, WhatsApp, Play Store) require clicking a Search button/bar before EditText appears
        if (inputNode == null) {
            AccessibilityNodeInfo trigger = !targetText.isEmpty() || !viewId.isEmpty()
                    ? findNode(targetText, viewId, false)
                    : findNode("search", "", false);
            if (trigger == null) trigger = findNode("ask", "", false);
            if (trigger != null) {
                AccessibilityNodeInfo clk = findClickableAncestor(trigger);
                boolean opened = clk != null && clk.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                if (!opened) {
                    Rect b = new Rect();
                    trigger.getBoundsInScreen(b);
                    dispatchTapGesture(b.centerX(), b.centerY(), 60);
                }
                try { Thread.sleep(380); } catch (InterruptedException ignored) {}
                root = getRootInActiveWindow();
                if (root != null) {
                    inputNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                    if (inputNode == null) inputNode = findFirstEditable(root);
                }
            }
        }

        if (inputNode == null) return errorJson("टाइप करने के लिए कोई इनपुट बॉक्स नहीं मिला।");

        inputNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        inputNode.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        try { Thread.sleep(80); } catch (InterruptedException ignored) {}

        Bundle bundle = new Bundle();
        bundle.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType);
        boolean ok = inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle);

        boolean submitted = false;
        if (ok && submit) {
            try { Thread.sleep(160); } catch (InterruptedException ignored) {}
            submitted = performEnterOrSubmit(inputNode);
        }
        return resultJson(ok, ok
                ? ("Typed \"" + textToType + "\"" + (submitted ? " & submitted." : "."))
                : "Failed typing.");
    }

    private boolean performEnterOrSubmit(AccessibilityNodeInfo inputNode) {
        if (inputNode != null && Build.VERSION.SDK_INT >= 30) {
            try {
                if (inputNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId())) {
                    return true;
                }
            } catch (Exception ignored) {}
        }
        for (String hint : Arrays.asList("send", "search", "submit", "go", "done", "खोजें", "भेजें")) {
            AccessibilityNodeInfo btn = findNode(hint, "", false);
            if (btn != null && !btn.isEditable()) {
                AccessibilityNodeInfo clk = findClickableAncestor(btn);
                if (clk != null && clk.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
            }
        }
        // Soft-keyboard bottom-right Search/Enter key heuristic
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return dispatchTapGesture(dm.widthPixels * 0.92f, dm.heightPixels * 0.93f, 55);
    }

    private int parseOrdinalIndex(String text) {
        if (text == null) return -1;
        String low = text.toLowerCase(Locale.US);
        if (low.contains("first") || low.contains("1st") || low.contains("पहला") || low.contains("पहली")) return 0;
        if (low.contains("second") || low.contains("2nd") || low.contains("दूसरा") || low.contains("दूसरी")) return 1;
        if (low.contains("third") || low.contains("3rd") || low.contains("तीसरा") || low.contains("तीसरी")) return 2;
        if (low.contains("fourth") || low.contains("4th") || low.contains("चौथा")) return 3;
        return -1;
    }

    private AccessibilityNodeInfo findNthContentClickable(int ordinalIdx) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int minY = (int) (dm.heightPixels * 0.16f);
        Queue<AccessibilityNodeInfo> q = new ArrayDeque<>();
        q.add(root);
        List<AccessibilityNodeInfo> hits = new ArrayList<>();
        while (!q.isEmpty()) {
            AccessibilityNodeInfo n = q.poll();
            if (n == null) continue;
            if (n.isVisibleToUser() && n.isClickable() && !n.isEditable()) {
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (r.top >= minY && r.width() > 80 && r.height() > 50) {
                    hits.add(n);
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) q.add(c);
            }
        }
        return (ordinalIdx >= 0 && ordinalIdx < hits.size()) ? hits.get(ordinalIdx) : null;
    }

    private List<String> expandQueryTerms(String qText) {
        List<String> terms = new ArrayList<>();
        if (qText == null || qText.trim().isEmpty()) return terms;
        String norm = qText.trim().toLowerCase(Locale.US);
        terms.add(norm);
        for (String[] group : BILINGUAL_ALIASES) {
            boolean matchesGroup = false;
            for (String g : group) {
                if (norm.equals(g) || norm.contains(g)) {
                    matchesGroup = true;
                    break;
                }
            }
            if (matchesGroup) {
                for (String g : group) {
                    if (!terms.contains(g)) terms.add(g);
                }
            }
        }
        return terms;
    }

    private String extractDescendantLabel(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 4) return "";
        int count = Math.min(10, node.getChildCount());
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo ch = node.getChild(i);
            if (ch == null) continue;
            CharSequence t = ch.getText();
            if (t != null && !t.toString().trim().isEmpty()) return t.toString().trim();
            CharSequence d = ch.getContentDescription();
            if (d != null && !d.toString().trim().isEmpty()) return d.toString().trim();
            String sub = extractDescendantLabel(ch, depth + 1);
            if (!sub.isEmpty()) return sub;
        }
        return "";
    }

    private AccessibilityNodeInfo findNode(String textQuery, String viewIdQuery, boolean preferEditable) {
        return findNode(textQuery, viewIdQuery, preferEditable, false);
    }

    private AccessibilityNodeInfo findNode(String textQuery, String viewIdQuery, boolean preferEditable, boolean preferLongClickable) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        int[] dims = getRealScreenSize();
        int sw = Math.max(1, dims[0]);
        int sh = Math.max(1, dims[1]);
        String rawLow = textQuery != null ? textQuery.trim().toLowerCase(Locale.US) : "";
        boolean wantTop = rawLow.contains("upar") || rawLow.contains("top") || rawLow.contains("upper") || rawLow.contains("ऊपर");
        boolean wantBot = rawLow.contains("niche") || rawLow.contains("bottom") || rawLow.contains("lower") || rawLow.contains("नीचे");
        boolean wantWide = rawLow.contains("poora") || rawLow.contains("pura") || rawLow.contains("full") || rawLow.contains("wide") || rawLow.contains("banner") || rawLow.contains("bada") || rawLow.contains("पूरा");
        String cleaned = rawLow.replaceAll("\\b(upar|wala|wali|poora|pura|full|wide|top|upper|bottom|lower|niche|button|btn|tab|icon|pe|par|ko|kar|karo|is|this|click|tap|hold|long|press|daba|dabao)\\b", " ")
                .replaceAll("\\s+", " ").trim();

        List<String> terms = expandQueryTerms(!cleaned.isEmpty() ? cleaned : rawLow);
        if (!rawLow.isEmpty() && !terms.contains(rawLow)) terms.add(rawLow);
        String qId = viewIdQuery != null ? viewIdQuery.trim().toLowerCase(Locale.US) : "";

        Queue<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    if (w != null && w.getRoot() != null && w.getRoot() != root) queue.add(w.getRoot());
                }
            }
        } catch (Exception ignored) {}

        AccessibilityNodeInfo bestNode = null;
        int bestScore = 0;

        while (!queue.isEmpty()) {
            AccessibilityNodeInfo node = queue.poll();
            if (node == null) continue;
            if (node.isVisibleToUser()) {
                String t = node.getText() != null ? node.getText().toString().trim().toLowerCase(Locale.US) : "";
                if (t.isEmpty() && Build.VERSION.SDK_INT >= 26 && node.getHintText() != null) {
                    t = node.getHintText().toString().trim().toLowerCase(Locale.US);
                }
                String d = node.getContentDescription() != null ? node.getContentDescription().toString().trim().toLowerCase(Locale.US) : "";
                if (t.isEmpty() && d.isEmpty() && (node.isClickable() || node.isLongClickable()) && node.getChildCount() > 0) {
                    d = extractDescendantLabel(node, 0).toLowerCase(Locale.US);
                }
                String id = node.getViewIdResourceName() != null ? node.getViewIdResourceName().toLowerCase(Locale.US) : "";
                String shortId = (id.contains(":id/") ? id.substring(id.indexOf(":id/") + 4) : id).replace('_', ' ').replace('-', ' ');

                Rect b = new Rect();
                node.getBoundsInScreen(b);
                if (b.width() <= 2 || b.height() <= 2) {
                    for (int i = 0; i < node.getChildCount(); i++) {
                        AccessibilityNodeInfo child = node.getChild(i);
                        if (child != null) queue.add(child);
                    }
                    continue;
                }

                int score = 0;
                if (!qId.isEmpty() && id.contains(qId)) score += 35;
                for (int i = 0; i < terms.size(); i++) {
                    String term = terms.get(i);
                    if (term.isEmpty()) continue;
                    int weight = (i == 0) ? 2 : 1;
                    if (t.equals(term) || d.equals(term) || shortId.equals(term)) score = Math.max(score, 42 * weight);
                    else if (t.startsWith(term) || d.startsWith(term) || shortId.startsWith(term)) score = Math.max(score, 28 * weight);
                    else if (t.contains(term) || d.contains(term) || shortId.contains(term)) score = Math.max(score, 16 * weight);
                    else {
                        String[] words = term.split("\\s+");
                        int hits = 0;
                        for (String w : words) {
                            if (w.length() >= 3 && (t.contains(w) || d.contains(w) || shortId.contains(w))) hits++;
                        }
                        if (hits > 0) score = Math.max(score, hits * 11);
                    }
                }

                // Pure spatial query ("upar poora button" / "top wide button") even if label isn't exact
                boolean isActionable = node.isClickable() || node.isLongClickable() || (!t.isEmpty() && b.height() >= 36);
                if (isActionable && (wantTop || wantBot || wantWide)) {
                    int spatialScore = 0;
                    if (wantTop && b.centerY() < sh * 0.34f) spatialScore += 22;
                    if (wantBot && b.centerY() > sh * 0.70f) spatialScore += 22;
                    if (wantWide && b.width() >= sw * 0.50f) spatialScore += 24;
                    if (cleaned.isEmpty() || score > 0) score += spatialScore;
                }

                if (score > 0) {
                    if (preferEditable && node.isEditable()) score += 50;
                    else if (preferLongClickable && node.isLongClickable()) score += 16;
                    else if (!preferEditable && node.isClickable()) score += 12;
                    if (wantTop && b.centerY() < sh * 0.35f) score += 10;
                    if (wantWide && b.width() >= sw * 0.50f) score += 12;
                    if (score > bestScore) {
                        bestScore = score;
                        bestNode = node;
                    }
                }
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        return bestNode;
    }

    private AccessibilityNodeInfo findFirstEditable(AccessibilityNodeInfo root) {
        Queue<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            AccessibilityNodeInfo node = queue.poll();
            if (node == null) continue;
            if (node.isEditable() && node.isVisibleToUser()) return node;
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findClickableAncestor(AccessibilityNodeInfo node) {
        return findClickableAncestor(node, false);
    }

    private AccessibilityNodeInfo findClickableAncestor(AccessibilityNodeInfo node, boolean preferLongClickable) {
        AccessibilityNodeInfo firstClickable = null;
        AccessibilityNodeInfo cur = node;
        for (int depth = 0; depth < 7 && cur != null; depth++) {
            if (preferLongClickable && cur.isLongClickable()) return cur;
            if (firstClickable == null && cur.isClickable()) {
                if (!preferLongClickable) return cur;
                firstClickable = cur;
            }
            cur = cur.getParent();
        }
        return firstClickable != null ? firstClickable : node;
    }

    private boolean dispatchTapGesture(float x, float y, long durationMs) {
        Path path = new Path();
        path.moveTo(x, y);
        return executeGesture(path, durationMs);
    }

    private boolean dispatchSwipeGesture(float x1, float y1, float x2, float y2, long durationMs) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        return executeGesture(path, Math.max(50, durationMs));
    }

    private boolean executeGesture(Path path, long durationMs) {
        List<GestureDescription.StrokeDescription> one = new ArrayList<>(1);
        one.add(new GestureDescription.StrokeDescription(path, 0, Math.max(40L, durationMs)));
        return executeStrokes(one, durationMs);
    }

    public void resetShooterContinuation() {
        synchronized (shooterLock) {
            heldJoyStroke = null;
            heldJoyX = -1f;
            heldJoyY = -1f;
        }
    }

    public void releaseContinuousSticks() {
        GestureDescription.StrokeDescription toRelease;
        float rx, ry;
        synchronized (shooterLock) {
            toRelease = heldJoyStroke;
            rx = heldJoyX;
            ry = heldJoyY;
            heldJoyStroke = null;
            heldJoyX = -1f;
            heldJoyY = -1f;
        }
        if (toRelease != null && rx >= 0f && ry >= 0f) {
            try {
                Path endPath = new Path();
                endPath.moveTo(rx, ry);
                endPath.lineTo(rx + 0.5f, ry);
                GestureDescription.StrokeDescription rel = toRelease.continueStroke(endPath, 0L, 25L, false);
                List<GestureDescription.StrokeDescription> list = new ArrayList<>(1);
                list.add(rel);
                executeStrokesRaw(list, 25L);
            } catch (Throwable ignored) {}
        }
    }

    public boolean dispatchFastTap(double nx, double ny, long durMs) {
        int[] dims = getRealScreenSize();
        float x = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, nx)) / 1000.0) * dims[0]), dims[0]);
        float y = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, ny)) / 1000.0) * dims[1]), dims[1]);
        resetShooterContinuation();
        return dispatchTapGesture(x, y, Math.max(35L, Math.min(1500L, durMs)));
    }

    public boolean dispatchFastSwipe(double nx1, double ny1, double nx2, double ny2, long durMs) {
        int[] dims = getRealScreenSize();
        float x1 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, nx1)) / 1000.0) * dims[0]), dims[0]);
        float y1 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, ny1)) / 1000.0) * dims[1]), dims[1]);
        float x2 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, nx2)) / 1000.0) * dims[0]), dims[0]);
        float y2 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, ny2)) / 1000.0) * dims[1]), dims[1]);
        resetShooterContinuation();
        return dispatchSwipeGesture(x1, y1, x2, y2, Math.max(40L, Math.min(1500L, durMs)));
    }

    /**
     * Zero-allocation dual-thumb shooter step using Android StrokeDescription willContinue=true
     * so the left joystick stays pressed smoothly across frames while right thumb aims/drags-headshot.
     */
    public boolean dispatchDualStickStep(
            double joyNx1, double joyNy1, double joyNx2, double joyNy2, long joyDurMs, boolean holdJoy,
            boolean hasRightFinger, double rNx1, double rNy1, double rNx2, double rNy2, long rDurMs) {
        int[] dims = getRealScreenSize();
        int w = dims[0], h = dims[1];
        float jx1 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, joyNx1)) / 1000.0) * w), w);
        float jy1 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, joyNy1)) / 1000.0) * h), h);
        float jx2 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, joyNx2)) / 1000.0) * w), w);
        float jy2 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, joyNy2)) / 1000.0) * h), h);
        long jDur = Math.max(45L, Math.min(400L, joyDurMs));

        GestureDescription.StrokeDescription nextJoyStroke;
        float finalJoyX = jx2;
        float finalJoyY = jy2;

        synchronized (shooterLock) {
            GestureDescription.StrokeDescription prev = heldJoyStroke;
            if (prev != null && heldJoyX >= 0f && heldJoyY >= 0f) {
                try {
                    Path jp = new Path();
                    jp.moveTo(heldJoyX, heldJoyY);
                    if (Math.abs(jx2 - heldJoyX) < 0.8f && Math.abs(jy2 - heldJoyY) < 0.8f) {
                        finalJoyX = clampCoord(heldJoyX + 0.6f, w);
                        finalJoyY = heldJoyY;
                    }
                    jp.lineTo(finalJoyX, finalJoyY);
                    nextJoyStroke = prev.continueStroke(jp, 0L, jDur, holdJoy);
                } catch (Throwable ignored) {
                    heldJoyStroke = null;
                    Path fresh = new Path();
                    fresh.moveTo(jx1, jy1);
                    if (Math.abs(jx2 - jx1) >= 0.5f || Math.abs(jy2 - jy1) >= 0.5f) {
                        fresh.lineTo(jx2, jy2);
                    }
                    finalJoyX = jx2;
                    finalJoyY = jy2;
                    nextJoyStroke = new GestureDescription.StrokeDescription(fresh, 0L, jDur, holdJoy);
                }
            } else {
                Path fresh = new Path();
                fresh.moveTo(jx1, jy1);
                if (Math.abs(jx2 - jx1) >= 0.5f || Math.abs(jy2 - jy1) >= 0.5f) {
                    fresh.lineTo(jx2, jy2);
                }
                nextJoyStroke = new GestureDescription.StrokeDescription(fresh, 0L, jDur, holdJoy);
            }
        }

        List<GestureDescription.StrokeDescription> strokes = new ArrayList<>(2);
        strokes.add(nextJoyStroke);
        long maxDur = jDur;

        if (hasRightFinger) {
            float rx1 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, rNx1)) / 1000.0) * w), w);
            float ry1 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, rNy1)) / 1000.0) * h), h);
            float rx2 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, rNx2)) / 1000.0) * w), w);
            float ry2 = clampCoord((float) ((Math.max(0.0, Math.min(1000.0, rNy2)) / 1000.0) * h), h);
            long rd = Math.max(35L, Math.min(350L, rDurMs));
            Path rp = new Path();
            rp.moveTo(rx1, ry1);
            if (Math.abs(rx2 - rx1) >= 0.5f || Math.abs(ry2 - ry1) >= 0.5f) {
                rp.lineTo(rx2, ry2);
            }
            strokes.add(new GestureDescription.StrokeDescription(rp, 0L, rd, false));
            if (rd > maxDur) maxDur = rd;
        }

        boolean ok = executeStrokesRaw(strokes, maxDur);
        synchronized (shooterLock) {
            if (ok && holdJoy) {
                heldJoyStroke = nextJoyStroke;
                heldJoyX = finalJoyX;
                heldJoyY = finalJoyY;
            } else {
                heldJoyStroke = null;
                heldJoyX = -1f;
                heldJoyY = -1f;
            }
        }
        return ok;
    }

    private static float clampCoord(float v, int max) {
        return Math.max(2f, Math.min(Math.max(3f, max - 3f), v));
    }

    private boolean executeStrokes(List<GestureDescription.StrokeDescription> strokes, long expectedEndMs) {
        resetShooterContinuation();
        return executeStrokesRaw(strokes, expectedEndMs);
    }

    private boolean executeStrokesRaw(List<GestureDescription.StrokeDescription> strokes, long expectedEndMs) {
        GestureDescription.Builder b = new GestureDescription.Builder();
        for (GestureDescription.StrokeDescription s : strokes) {
            b.addStroke(s);
        }
        GestureDescription gesture = b.build();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean completed = new AtomicBoolean(false);
        boolean dispatched = dispatchGesture(gesture, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription gestureDescription) { completed.set(true); latch.countDown(); }
            @Override public void onCancelled(GestureDescription gestureDescription) { latch.countDown(); }
        }, null);
        if (!dispatched) return false;
        long waitLimit = Math.max(1200L, Math.min(6000L, expectedEndMs + 450L));
        try { latch.await(waitLimit, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
        return completed.get();
    }

    private JSONObject resultJson(boolean ok, String msg) throws Exception {
        JSONObject res = new JSONObject();
        res.put("success", ok);
        res.put(ok ? "message" : "error", msg);
        return res;
    }

    private JSONObject errorJson(String msg) throws Exception {
        return resultJson(false, msg);
    }
}
