package com.auto2d.studio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.Toast;
import android.widget.VideoView;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity implements JarvisForegroundService.UiListener {

    private static final int REQ_NOTIF = 101;
    private static final int REQ_SAF_TREE = 102;
    private static final int REQ_PICK_AUDIO = 103;
    private static final int REQ_ALL_PERMS = 104;
    private static final int REQ_ASSISTANT_ROLE = 105;
    private static final int REQ_PICK_CHAT_MEDIA = 106;

    private static final int CURRENT_BUILD_VERSION = 69;

    private StudioPrefs prefs;
    private WebView webView;
    private FrameLayout bannerContainer;
    private LevelPlayAdsManager adsManager;
    private StudioWebBridge bridge;
    private long lastAgyDialogAt = 0L;
    private volatile boolean uiCanPopBack = false;
    private volatile boolean orbAutoShownOnLeave = false;
    private static volatile MainActivity activeInstance;

    private final BroadcastReceiver authReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            emitJs("window.refreshStudioState && window.refreshStudioState();");
            if (bridge != null) {
                bridge.loadMcpConnectors();
                bridge.loadAllPlugins();
            }
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = this;
        prefs = new StudioPrefs(this);
        bridge = new StudioWebBridge(this, prefs);

        if (prefs.isJarvisEnabled()) {
            Intent svc = new Intent(this, JarvisForegroundService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        }

        // Clear any stale hot-synced HTML from previous APK builds so v6.0.0 UI loads fresh
        int prevVer = getSharedPreferences("jarvis_build_meta", MODE_PRIVATE).getInt("ver_code", 0);
        if (prevVer != CURRENT_BUILD_VERSION) {
            clearLiveBundle();
            getSharedPreferences("jarvis_build_meta", MODE_PRIVATE).edit().putInt("ver_code", CURRENT_BUILD_VERSION).apply();
        }

        LinearLayout rootContainer = new LinearLayout(this);
        rootContainer.setOrientation(LinearLayout.VERTICAL);
        rootContainer.setBackgroundColor(Color.parseColor("#040711"));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#040711"));
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                request.grant(request.getResources());
            }
        });
        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(bridge, "Auto2D");

        rootContainer.addView(webView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        bannerContainer = new FrameLayout(this);
        bannerContainer.setBackgroundColor(Color.parseColor("#040711"));
        bannerContainer.setVisibility(View.INVISIBLE);
        rootContainer.addView(bannerContainer, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 1));

        setContentView(rootContainer);
        loadStudioUi();
        handleLaunchIntent(getIntent());

        adsManager = new LevelPlayAdsManager(this, prefs);
        adsManager.setStatusListener(() -> {
            if (adsManager != null) {
                emitJs("window.onAdsStatusUpdated && window.onAdsStatusUpdated(" + adsManager.getStatusJson().toString() + ");");
            }
        });
        adsManager.init(bannerContainer);

        // Check zero-reinstall hot-sync quietly in background if configured
        if (!prefs.getSafTreeUri().isEmpty() || !prefs.getLiveBundleUrl().isEmpty()) {
            new Thread(() -> {
                String res = performHotSync();
                if (res.startsWith("UPDATED:")) {
                    runOnUiThread(this::loadStudioUi);
                }
            }).start();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleLaunchIntent(intent);
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("trigger_voice", false)) {
            prefs.setJarvisEnabled(true);
            Intent svc = new Intent(this, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_START_LIVE_CALL);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        }
        String agyDoneEmail = intent.getStringExtra("agy_completed_email");
        if (agyDoneEmail != null) {
            showAgyCompletedDialog(agyDoneEmail);
        }
        if (intent.hasExtra("open_tab")) {
            final int tabIdx = intent.getIntExtra("open_tab", 4);
            if (webView != null) {
                webView.postDelayed(() -> emitJs("window.goTab && goTab(" + tabIdx + ");"), 450);
            }
        }
    }

    public static boolean isUiVisible() {
        return activeInstance != null && !activeInstance.isFinishing() && !activeInstance.isDestroyed();
    }

    private static volatile boolean uiForegrounded = false;

    public static boolean isForegrounded() {
        return uiForegrounded && isUiVisible();
    }

    public static JSONObject dispatchUiControl(Context ctx, String action, String target, String value) {
        JSONObject out = new JSONObject();
        try {
            String act = action == null ? "" : action.trim().toLowerCase(Locale.US);
            String tgt = target == null ? "" : target.trim();
            String val = value == null ? "" : value.trim();
            MainActivity cur = activeInstance;

            if ("open_app".equals(act) || "show".equals(act) || cur == null || cur.isFinishing()) {
                Intent i = new Intent(ctx, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                if ("open_tab".equals(act) || "tab".equals(act)) {
                    i.putExtra("open_tab", resolveTabIndex(tgt.isEmpty() ? val : tgt));
                }
                ctx.startActivity(i);
                if (cur == null || cur.isFinishing()) {
                    return out.put("success", true).put("message", "Jarvis ऐप स्क्रीन खोल दी है।");
                }
            }

            if ("open_tab".equals(act) || "tab".equals(act)) {
                int idx = resolveTabIndex(tgt.isEmpty() ? val : tgt);
                cur.emitJs("window.goTab && goTab(" + idx + ");");
                return out.put("success", true).put("tab", idx).put("message", "Jarvis टैब #" + idx + " खोल दिया।");
            }
            if ("scroll".equals(act)) {
                int dy = "up".equalsIgnoreCase(tgt) || "up".equalsIgnoreCase(val) ? -480 : 480;
                cur.emitJs("window.scrollBy({top:" + dy + ",behavior:'smooth'});");
                return out.put("success", true).put("message", "Jarvis ऐप स्क्रॉल किया।");
            }
            if ("click_button".equals(act) || "click".equals(act) || "tap".equals(act)) {
                String js = "(function(){var q=" + JSONObject.quote(tgt.toLowerCase(Locale.US)) + ";"
                        + "var els=Array.from(document.querySelectorAll('button,a,.chip,.nav-item,.side-item,.conn-card button,[onclick]'));"
                        + "els=els.filter(function(e){var r=e.getBoundingClientRect();return r.width>8&&r.height>8&&getComputedStyle(e).visibility!=='hidden';});"
                        + "var best=null,bestS=0;"
                        + "var wantTop=(q.indexOf('upar')>=0||q.indexOf('top')>=0);"
                        + "var wantWide=(q.indexOf('poora')>=0||q.indexOf('full')>=0||q.indexOf('wide')>=0);"
                        + "for(var i=0;i<els.length;i++){var el=els[i];var tx=(el.innerText||el.getAttribute('aria-label')||'').trim().toLowerCase();"
                        + "var r=el.getBoundingClientRect();var s=0;"
                        + "if(tx===q)s=100;else if(tx.indexOf(q)>=0&&q.length>=2)s=70;else{var ws=q.split(/\\s+/);for(var w of ws){if(w.length>=3&&tx.indexOf(w)>=0)s+=25;}}"
                        + "if(wantTop&&r.top<260)s+=20;if(wantWide&&r.width>window.innerWidth*0.45)s+=22;"
                        + "if(s>bestS){bestS=s;best=el;}}"
                        + "if(best){best.scrollIntoView({block:'center'});best.click();}"
                        + "})()";
                cur.emitJs(js);
                return out.put("success", true).put("message", "Jarvis ऐप में \"" + tgt + "\" कंट्रोल दबाया।");
            }
            if ("refresh".equals(act)) {
                cur.emitJs("window.refreshStudioState && refreshStudioState();");
                return out.put("success", true).put("message", "Jarvis UI रिफ्रेश हो गया।");
            }
            if ("render_3d".equals(act)) {
                cur.emitJs("window.goTab && goTab(0); window.startRender && startRender(true);");
                return out.put("success", true).put("message", "Auto3D वीडियो रेंडर शुरू!");
            }
            cur.emitJs("window.refreshStudioState && refreshStudioState();");
            return out.put("success", true).put("message", "Jarvis UI एक्शन पूरा हुआ।");
        } catch (Exception e) {
            try { return out.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) { return out; }
        }
    }

    private static int resolveTabIndex(String raw) {
        if (raw == null) return 5;
        String s = raw.trim().toLowerCase(Locale.US);
        try {
            int n = Integer.parseInt(s);
            if (n >= 0 && n <= 7) return n;
        } catch (Exception ignored) {}
        if (s.contains("studio") || s.contains("video") || s.contains("3d") || s.contains("cineforge")) return 0;
        if (s.contains("setup") || s.contains("setting") || s.contains("perm") || s.contains("key") || s.contains("ads")) return 4;
        if (s.contains("chat") || s.contains("work") || s.contains("agy") || s.contains("browser") || s.contains("vault") || s.contains("upload")) return 6;
        return 5;
    }

    private void showAgyCompletedDialog(String email) {
        long now = System.currentTimeMillis();
        if (now - lastAgyDialogAt < 4000L) return;
        lastAgyDialogAt = now;
        runOnUiThread(() -> {
            try {
                if (isFinishing() || isDestroyed()) return;
                String sub = (email != null && !email.isEmpty())
                        ? ("Connected Google account: " + email + "\n\nAntiGravity auto-switch & multi-account sync is active.")
                        : "Your Google account connected cleanly to AntiGravity.\nCommands are now ready.";
                new AlertDialog.Builder(this)
                        .setTitle("Connected")
                        .setMessage(sub)
                        .setPositiveButton("Great", (d, w) -> emitJs("window.refreshStudioState && window.refreshStudioState();"))
                        .show();
                emitJs("window.refreshStudioState && window.refreshStudioState();");
                if (bridge != null) bridge.checkAntiGravityStatus();
            } catch (Exception ignored) {}
        });
    }

    public void requestAllRuntimePermissions() {
        java.util.ArrayList<String> needed = new java.util.ArrayList<>();
        java.util.ArrayList<String> perms = new java.util.ArrayList<>();
        java.util.Collections.addAll(perms,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        );
        if (Build.VERSION.SDK_INT >= 31) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
            perms.add(Manifest.permission.READ_MEDIA_IMAGES);
            perms.add(Manifest.permission.READ_MEDIA_VIDEO);
            perms.add(Manifest.permission.READ_MEDIA_AUDIO);
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            if (Build.VERSION.SDK_INT <= 29) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }
        try {
            if (getPackageManager().getPermissionInfo("com.termux.permission.RUN_COMMAND", 0) != null) {
                perms.add("com.termux.permission.RUN_COMMAND");
            }
        } catch (Exception ignored) {}
        for (String p : perms) {
            try {
                if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) needed.add(p);
            } catch (Exception ignored) {}
        }
        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), REQ_ALL_PERMS);
        } else {
            Toast.makeText(this, "सभी रनटाइम परमिशन पहले से चालू हैं!", Toast.LENGTH_SHORT).show();
            emitJs("window.refreshStudioState && window.refreshStudioState();");
        }
    }

    public boolean isAllFilesAccessGranted() {
        if (Build.VERSION.SDK_INT >= 30) {
            try { return Environment.isExternalStorageManager(); } catch (Exception ignored) { return false; }
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    public void openAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception e) {
                try {
                    Intent i = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    return;
                } catch (Exception ignored) {}
            }
        }
        requestAllRuntimePermissions();
    }

    public boolean isDefaultAssistantHeld() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                RoleManager rm = (RoleManager) getSystemService(ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    return true;
                }
            } catch (Exception ignored) {}
        }
        try {
            String cur = Settings.Secure.getString(getContentResolver(), "assistant");
            return cur != null && cur.contains(getPackageName());
        } catch (Exception ignored) {}
        return false;
    }

    public void requestDefaultAssistant() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                RoleManager rm = (RoleManager) getSystemService(ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), REQ_ASSISTANT_ROLE);
                    return;
                }
            } catch (Exception ignored) {}
        }
        try {
            startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    public void openSideButtonAssistantSetup() {
        boolean alreadyHeld = isDefaultAssistantHeld();
        if (!alreadyHeld) {
            requestDefaultAssistant();
        }
        new AlertDialog.Builder(this)
                .setTitle("⚡ Power / Side Button (Gemini की तरह)")
                .setMessage((alreadyHeld ? "✅ Jarvis अभी Default Digital Assistant सेट है!\n\n"
                        : "1️⃣ 'Default Digital Assistant app' में 'Jarvis' चुनें (और 'Use screenshot' ON रखें)।\n\n")
                        + "2️⃣ Samsung फ़ोन (SM-A166P) में:\n"
                        + "Settings → Advanced features → Side button → Long press → 'Digital assistant' चुनें।\n\n"
                        + "(अगर Samsung केवल Google/Bixby दिखाए, तो Assistant चुनने के बाद '🧪 टेस्ट करें' से तुरंत फ्लोटिंग शीट देख सकते हैं।)")
                .setPositiveButton("Assistant Settings", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    }
                })
                .setNeutralButton("Samsung Side Key", (d, w) -> {
                    try {
                        Intent sk = new Intent();
                        sk.setClassName("com.android.settings", "com.android.settings.Settings$SideKeySettingsActivity");
                        sk.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(sk);
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(Settings.ACTION_SETTINGS));
                        } catch (Exception ignored) {}
                    }
                })
                .setNegativeButton("🧪 टेस्ट शीट", (d, w) -> {
                    if (bridge != null) bridge.triggerAssistantPopupNow();
                })
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        emitJs("window.refreshStudioState && window.refreshStudioState();");
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
        uiForegrounded = true;
        JarvisForegroundService.addUiListener(this);
        if (adsManager != null) adsManager.resumeBanner();
        // Hide duplicate floating orb while inside MainActivity's front Orb screen
        if (orbAutoShownOnLeave && JarvisForegroundService.isOverlayShowing() && !JarvisForegroundService.isGamePlaying()) {
            orbAutoShownOnLeave = false;
            Intent hide = new Intent(this, JarvisForegroundService.class);
            hide.setAction(JarvisForegroundService.ACTION_HIDE_OVERLAY);
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(hide); else startService(hide);
            } catch (Exception ignored) {}
        }
        IntentFilter f = new IntentFilter(OAuthManager.ACTION_AUTH_UPDATED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(authReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(authReceiver, f);
        }
        JarvisForegroundService.tryAutoRestoreAccessibilityFromResume(this);
        emitJs("window.refreshStudioState && window.refreshStudioState();");
        if (prefs != null && prefs.isBankSafePaused() && JarvisForegroundService.isServiceRunning()) {
            Intent ex = new Intent(this, JarvisForegroundService.class);
            ex.setAction(JarvisForegroundService.ACTION_EXIT_BANK_SAFE_MODE);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(ex); else startService(ex);
        }
        if (bridge != null) {
            JarvisForegroundService.reconnectBridgeIfRunning();
            bridge.loadMcpConnectors();
            bridge.loadAllPlugins();
        }
        handleSharedChatIntent(getIntent());
    }

    private void handleSharedChatIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data == null && Intent.ACTION_SEND.equals(intent.getAction())) {
            try {
                Object extra = intent.getExtras() != null ? intent.getExtras().get(Intent.EXTRA_STREAM) : null;
                if (extra instanceof Uri) data = (Uri) extra;
            } catch (Exception ignored) {}
        }
        if (data == null) return;
        final Uri uri = data;
        final String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.US) : "";
        final String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.US) : "";
        boolean isDeepChat = ("jarvisai".equals(scheme) || "jarvisos".equals(scheme)) && "chat".equals(host);
        boolean isJsonFile = "content".equals(scheme) || "file".equals(scheme);
        if (!isDeepChat && !isJsonFile) return;

        // Clear intent data so onResume doesn't re-import the same payload twice
        try { intent.setData(null); setIntent(intent); } catch (Exception ignored) {}

        new Thread(() -> {
            try {
                String rawJson = null;
                if (isDeepChat) {
                    String encoded = uri.getQueryParameter("d");
                    if (encoded != null && !encoded.isEmpty()) {
                        byte[] decoded;
                        try {
                            decoded = Base64.decode(encoded, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                        } catch (IllegalArgumentException e) {
                            decoded = Base64.decode(encoded, Base64.DEFAULT);
                        }
                        rawJson = new String(decoded, StandardCharsets.UTF_8);
                    }
                } else {
                    String type = getContentResolver().getType(uri);
                    String tail = uri.toString().toLowerCase(Locale.US);
                    if ((type == null || !type.contains("json")) && !tail.contains(".json") && !tail.contains("jarvischat")) {
                        return;
                    }
                    try (InputStream is = getContentResolver().openInputStream(uri)) {
                        if (is == null) return;
                        byte[] bytes = readStream(is);
                        if (bytes.length > 2_500_000) return;
                        rawJson = new String(bytes, StandardCharsets.UTF_8);
                    }
                }
                if (rawJson == null || !rawJson.trim().startsWith("{")) return;
                JSONObject pkg = new JSONObject(rawJson);
                JSONArray msgs = pkg.optJSONArray("messages");
                if (msgs == null || msgs.length() == 0) return;
                JSONObject th = pkg.optJSONObject("thread");
                String title = th != null ? th.optString("title", "Shared Chat") : pkg.optString("title", "Shared Chat");
                for (int i = 0; i + 1 < msgs.length(); i += 2) {
                    JSONObject u = msgs.optJSONObject(i);
                    JSONObject a = msgs.optJSONObject(i + 1);
                    String ut = u != null ? u.optString("content", u.optString("text", "")) : "";
                    String at = a != null ? a.optString("content", a.optString("text", "")) : "";
                    if (!ut.isEmpty() || !at.isEmpty()) {
                        prefs.appendPersistentChatTurn(ut.isEmpty() ? "(shared)" : ut, at.isEmpty() ? "(shared)" : at);
                    }
                }
                final String fTitle = title;
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "Opened shared chat: " + fTitle, Toast.LENGTH_SHORT).show();
                    emitJs("window.onSharedChatOpened && window.onSharedChatOpened(" + JSONObject.quote(fTitle) + ");");
                });
            } catch (Exception ignored) {}
        }, "JarvisAiShareImport").start();
    }

    @Override
    protected void onPause() {
        uiForegrounded = false;
        if (adsManager != null) adsManager.pauseBanner();
        JarvisForegroundService.removeUiListener(this);
        super.onPause();
        try { unregisterReceiver(authReceiver); } catch (Exception ignored) {}
    }

    @Override
    protected void onDestroy() {
        if (adsManager != null) adsManager.destroy();
        super.onDestroy();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (prefs != null && prefs.isJarvisEnabled() && prefs.isBackToOrbEnabled()
                && !prefs.isBankSafePaused() && Settings.canDrawOverlays(this)) {
            showFloatingOrbOnlyNow();
        }
    }

    public void showFloatingOrbOnlyNow() {
        try {
            if (!Settings.canDrawOverlays(this)) return;
            orbAutoShownOnLeave = true;
            Intent orbIntent = new Intent(this, JarvisForegroundService.class);
            orbIntent.setAction(JarvisForegroundService.ACTION_SHOW_ORB_ONLY);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(orbIntent); else startService(orbIntent);
        } catch (Exception ignored) {}
    }

    public void setUiCanPopBack(boolean canPop) {
        this.uiCanPopBack = canPop;
    }

    public LevelPlayAdsManager getAdsManager() {
        return adsManager;
    }

    public void triggerInterstitialAfterRender() {
        if (adsManager != null) {
            runOnUiThread(() -> adsManager.showInterstitialIfReady());
        }
    }

    public void triggerNaturalAdBreak() {
        if (adsManager != null) {
            runOnUiThread(() -> adsManager.showInterstitialWithPlacement("workspace_transition", true));
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && JarvisForegroundService.isAgyLoginPending()) {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip()) {
                    ClipData clip = cm.getPrimaryClip();
                    if (clip != null && clip.getItemCount() > 0) {
                        CharSequence cs = clip.getItemAt(0).coerceToText(this);
                        if (cs != null && JarvisForegroundService.trySubmitClipboardOAuthCode(cs.toString())) {
                            Toast.makeText(this, "🔑 AntiGravity कोड ऑटो-डिटेक्ट हुआ — जुड़ रहा है...", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    @Override public void onBridgeConnectionChanged(boolean connected) {
        emitJs("window.onJarvisBridgeStatus && window.onJarvisBridgeStatus(" + connected + ");");
    }
    @Override public void onServerEvent(JSONObject event) {
        emitJs("window.onJarvisServerEvent && window.onJarvisServerEvent(" + event.toString() + ");");
        if (event != null && "agy_login_done".equals(event.optString("type"))) {
            showAgyCompletedDialog(event.optString("email", ""));
        } else if (event != null && "mcp_oauth_completed".equals(event.optString("type"))) {
            final boolean ok = event.optBoolean("success", false);
            final String label = event.optString("name", event.optString("id", "MCP"));
            final int tCnt = event.optInt("toolCount", 0);
            runOnUiThread(() -> Toast.makeText(this,
                    ok ? ("✅ " + label + " Connected (" + tCnt + " tools)!") : ("⚠️ Auth: " + event.optString("error", "failed")),
                    Toast.LENGTH_LONG).show());
            if (bridge != null) bridge.loadMcpConnectors();
            emitJs("window.onMcpOAuthCompleted && window.onMcpOAuthCompleted(" + event.toString() + ");");
        }
    }
    @Override public void onVoiceStatusChanged(String status) {
        emitJs("window.onJarvisVoiceStatus && window.onJarvisVoiceStatus(" + JSONObject.quote(status) + ");");
    }
    @Override public void onLiveCallChanged(boolean active, boolean muted, boolean speaker, String role, String text) {
        try {
            JSONObject o = new JSONObject()
                .put("active", active).put("muted", muted).put("speaker", speaker)
                .put("role", role).put("text", text);
            emitJs("window.onJarvisCallEvent && window.onJarvisCallEvent(" + o.toString() + ");");
        } catch (Exception ignored) {}
    }
    @Override public void onReactorStateChanged(ArcReactorView.State state) {
        emitJs("window.onJarvisReactorState && window.onJarvisReactorState(" + JSONObject.quote(state.name()) + ");");
    }
    @Override public void onLiveAudioLevel(float inAmp, float outAmp) {
        emitJs("window.onJarvisLiveLevel && window.onJarvisLiveLevel(" + inAmp + "," + outAmp + ");");
    }
    @Override public void onLiveEngineInfo(String engine, String detail) {
        emitJs("window.onJarvisEngineInfo && window.onJarvisEngineInfo("
                + JSONObject.quote(engine) + "," + JSONObject.quote(detail) + ");");
    }
    @Override public void onLiveStreamText(String role, String text, boolean isInterim, boolean isFinalTurn) {
        try {
            JSONObject o = new JSONObject()
                    .put("role", role)
                    .put("text", text == null ? "" : text)
                    .put("interim", isInterim)
                    .put("finalTurn", isFinalTurn);
            emitJs("window.onJarvisStreamText && window.onJarvisStreamText(" + o.toString() + ");");
        } catch (Exception ignored) {}
    }
    @Override public void onCameraFrame(String dataUri, boolean active, boolean front) {
        emitJs("window.onJarvisCameraFrame && window.onJarvisCameraFrame("
                + JSONObject.quote(dataUri == null ? "" : dataUri) + "," + active + "," + front + ");");
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        if (uiCanPopBack) {
            emitJs("window.handleAndroidBack && window.handleAndroidBack();");
            return;
        }
        if (prefs != null && prefs.isJarvisEnabled() && prefs.isBackToOrbEnabled() && Settings.canDrawOverlays(this)) {
            showFloatingOrbOnlyNow();
            moveTaskToBack(true);
            return;
        }
        super.onBackPressed();
    }

    public void loadStudioUi() {
        File liveHtml = new File(getLiveBundleDir(), "studio_ui.html");
        if (liveHtml.exists() && liveHtml.length() > 500) {
            webView.loadUrl("file://" + liveHtml.getAbsolutePath());
        } else {
            webView.loadUrl("file:///android_asset/studio_ui.html");
        }
    }

    public void clearLiveBundle() {
        File liveHtml = new File(getLiveBundleDir(), "studio_ui.html");
        if (liveHtml.exists()) liveHtml.delete();
        prefs.setBundleUpdatedAt("Built-in v1.1");
    }

    private File getLiveBundleDir() {
        File d = new File(getFilesDir(), "live_bundle");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public void emitJs(String js) {
        if (webView == null) return;
        runOnUiThread(() -> webView.evaluateJavascript(js, null));
    }

    public void launchSafFolderPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_SAF_TREE);
    }

    public void launchAudioPicker() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("audio/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(Intent.createChooser(i, "Select Song / Audio"), REQ_PICK_AUDIO);
    }

    public void launchChatMediaPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*", "text/*", "application/json", "application/pdf", "application/javascript"});
        try {
            startActivityForResult(Intent.createChooser(i, "Attach Video, Image or Small File"), REQ_PICK_CHAT_MEDIA);
        } catch (Exception e) {
            Intent fb = new Intent(Intent.ACTION_GET_CONTENT);
            fb.setType("*/*");
            fb.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(fb, "Attach Video, Image or File"), REQ_PICK_CHAT_MEDIA);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAF_TREE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri treeUri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            prefs.setSafTreeUri(treeUri.toString());
            Toast.makeText(this, "Hot-Sync फ़ोल्डर सेट हो गया!", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String msg = performHotSync();
                runOnUiThread(() -> {
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    loadStudioUi();
                });
            }).start();
        } else if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String dispName = queryDisplayName(uri);
            Toast.makeText(this, "गाना सेव हो रहा है: " + dispName, Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    File dest = new File(getFilesDir(), "picked_music.audio");
                    try (InputStream is = getContentResolver().openInputStream(uri);
                         FileOutputStream fos = new FileOutputStream(dest)) {
                        if (is == null) throw new Exception("फ़ाइल खोली नहीं जा सकी");
                        byte[] buf = new byte[8192];
                        int r;
                        while ((r = is.read(buf)) != -1) {
                            fos.write(buf, 0, r);
                        }
                    }
                    prefs.setSelectedSong(dispName, dest.getAbsolutePath());
                    runOnUiThread(() -> {
                        Toast.makeText(this, "गाना लग गया: " + dispName, Toast.LENGTH_SHORT).show();
                        emitJs("window.refreshStudioState && window.refreshStudioState();");
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(this, "ऑडियो पढ़ने में दिक्कत: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                }
            }).start();
        } else if (requestCode == REQ_PICK_CHAT_MEDIA && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            Toast.makeText(this, "मीडिया / फ़ाइल पढ़ रहे हैं...", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                MediaLinkAnalyzer.PendingAttachment att = MediaLinkAnalyzer.inspectPickedUri(this, uri);
                MediaLinkAnalyzer.setPendingAttachment(att);
                JSONObject summary = att.toUiSummaryJson();
                runOnUiThread(() -> emitJs("window.onChatMediaAttached && window.onChatMediaAttached(" + summary.toString() + ");"));
            }).start();
        }
    }

    private String queryDisplayName(Uri uri) {
        String fallback = "Phone Audio";
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) return n.trim();
            }
        } catch (Exception ignored) {}
        String last = uri.getLastPathSegment();
        return (last != null && !last.isEmpty()) ? last : fallback;
    }

    public String performHotSync() {
        try {
            byte[] nextBytes = null;
            String source = "";

            // 1. Check SAF Local Folder first (studio_ui.html)
            String treeStr = prefs.getSafTreeUri();
            if (!treeStr.isEmpty()) {
                Uri treeUri = Uri.parse(treeStr);
                String docId = DocumentsContract.getTreeDocumentId(treeUri);
                Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
                try (Cursor c = getContentResolver().query(childrenUri, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                }, null, null, null)) {
                    if (c != null) {
                        while (c.moveToNext()) {
                            String id = c.getString(0);
                            String name = c.getString(1);
                            if ("studio_ui.html".equalsIgnoreCase(name)) {
                                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id);
                                try (InputStream is = getContentResolver().openInputStream(docUri)) {
                                    nextBytes = readStream(is);
                                    source = "Local Folder";
                                }
                                break;
                            }
                        }
                    }
                }
            }

            // 2. Fallback to HTTPS Bundle URL
            if (nextBytes == null && !prefs.getLiveBundleUrl().isEmpty()) {
                HttpJson.Resp r = HttpJson.get(prefs.getLiveBundleUrl(), null, 15000);
                if (r.ok && r.body != null && r.body.contains("<!DOCTYPE html")) {
                    nextBytes = r.body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    source = "HTTPS URL";
                }
            }

            if (nextBytes == null || nextBytes.length < 500) {
                return "कोई नया studio_ui.html बंडल नहीं मिला";
            }

            File dst = new File(getLiveBundleDir(), "studio_ui.html");
            if (dst.exists() && dst.length() == nextBytes.length) {
                byte[] cur = readStream(new java.io.FileInputStream(dst));
                if (java.util.Arrays.equals(cur, nextBytes)) {
                    return "पहले से ही लेटेस्ट UI सक्रिय है";
                }
            }

            try (FileOutputStream fos = new FileOutputStream(dst)) {
                fos.write(nextBytes);
            }
            String ts = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
            prefs.setBundleUpdatedAt("Synced (" + source + " @ " + ts + ")");
            prefs.addLog("Zero-Reinstall Hot-Sync अपडेट लागू: " + source);
            return "UPDATED: नया UI लागू हो गया (" + source + ")";
        } catch (Exception e) {
            return "Hot-Sync त्रुटि: " + e.getMessage();
        }
    }

    private static byte[] readStream(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    public void showVideoPlayerDialog(File mp4) {
        VideoView vv = new VideoView(this);
        vv.setVideoURI(MediaContentProvider.uriForVaultFile(mp4.getName()));
        MediaController mc = new MediaController(this);
        mc.setAnchorView(vv);
        vv.setMediaController(mc);
        vv.setOnPreparedListener(mp -> vv.start());
        vv.setOnErrorListener((mp, what, extra) -> {
            Toast.makeText(this, "प्लेयर त्रुटि (" + what + ") — Share से खोलें", Toast.LENGTH_SHORT).show();
            return true;
        });

        FrameLayout holder = new FrameLayout(this);
        holder.setBackgroundColor(Color.BLACK);
        holder.addView(vv, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this, 400), Gravity.CENTER
        ));

        new AlertDialog.Builder(this)
            .setTitle(mp4.getName())
            .setView(holder)
            .setPositiveButton("Close", (d, w) -> vv.stopPlayback())
            .show();
    }
}
