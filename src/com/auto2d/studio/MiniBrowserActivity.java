package com.auto2d.studio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sleek Multi-Tab In-App Mini Browser v2 for J.A.R.V.I.S.:
 * - Dark-glass futuristic chrome UI with DuckDuckGo default privacy search & voice mic
 * - Built-in Ad & Tracker Shield, Reader Mode, Find-in-Page, Desktop UA toggle, WebRTC Mic/Cam support
 * - Multi-tab switcher + "Ask Jarvis / AGY / Long Mission" AI sheet with direct Gemini offline-core fallback
 */
public class MiniBrowserActivity extends Activity {

    public static final String EXTRA_URL = "browser_url";
    public static final String EXTRA_EXTRACT_API_AUTO = "extract_api_auto";
    public static final String EXTRA_EXTRACT_API_PROVIDER = "extract_api_provider";
    public static final String EXTRA_SAVE_EXTRACTED_KEY = "save_extracted_key";
    public static volatile MiniBrowserActivity activeInstance;
    private static final int REQ_VOICE_SEARCH = 212;

    private static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final String DEFAULT_HOME_URL = "https://duckduckgo.com";
    private static final Set<String> AD_HOSTS = new HashSet<>(Arrays.asList(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
            "pagead2.googlesyndication.com", "facebook.net", "connect.facebook.net", "scorecardresearch.com",
            "quantserve.com", "taboola.com", "outbrain.com", "ads.yahoo.com", "adnxs.com", "criteo.com",
            "pubmatic.com", "rubiconproject.com", "openx.net", "amazon-adsystem.com", "mgid.com", "propellerads.com"
    ));

    private static class BrowserTab {
        WebView webView;
        String title = "New Tab";
        String url = DEFAULT_HOME_URL;
        boolean desktopMode = false;
    }

    private StudioPrefs prefs;
    private final ExecutorService aiExecutor = Executors.newCachedThreadPool();
    private final List<BrowserTab> tabs = new ArrayList<>();
    private int activeTabIdx = -1;

    private FrameLayout webContainer;
    private EditText edtUrl;
    private TextView txtLock;
    private Button btnDesktop;
    private Button btnShield;
    private Button btnTabsCount;
    private Button btnBack;
    private Button btnFwd;
    private ProgressBar progressBar;
    private HorizontalScrollView bookmarksStrip;
    private LinearLayout googleAuthBanner;
    private LinearLayout findBar;
    private EditText edtFind;
    private int adsBlockedCount = 0;

    // Multi-Tab Sheet & Reader Sheet
    private FrameLayout tabsOverlay;
    private LinearLayout tabsListBox;
    private FrameLayout readerOverlay;
    private TextView txtReaderTitle;
    private TextView txtReaderBody;

    // Slide-Up AI Assistant Sheet
    private FrameLayout aiOverlay;
    private TextView txtAiPageBadge;
    private TextView txtAiOutput;
    private EditText edtAiPrompt;
    private String lastPageTitle = "";
    private String lastPageUrl = "";
    private String lastPageText = "";
    private String lastAiReplyText = "";
    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private volatile boolean extractPending = false;
    private volatile boolean extractWaitForLogin = false;
    private volatile boolean extractSaveKey = true;
    private volatile String extractProviderHint = "";
    private volatile int extractAttempts = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = this;
        prefs = new StudioPrefs(this);
        initTts();
        buildUi();

        handleIncomingIntent(getIntent(), true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        setIntent(intent);
        handleIncomingIntent(intent, false);
    }

    private void handleIncomingIntent(Intent intent, boolean isInitialCreate) {
        String rawUrl = intent != null ? intent.getStringExtra(EXTRA_URL) : "";
        boolean autoExtract = intent != null && intent.getBooleanExtra(EXTRA_EXTRACT_API_AUTO, false);
        String provHint = intent != null ? intent.getStringExtra(EXTRA_EXTRACT_API_PROVIDER) : "";
        boolean saveKey = intent == null || intent.getBooleanExtra(EXTRA_SAVE_EXTRACTED_KEY, true);

        if (provHint != null && !provHint.trim().isEmpty()) {
            extractProviderHint = provHint.trim();
        }
        String u = resolveInputToUrl(rawUrl);
        if (u.isEmpty() && autoExtract && !extractProviderHint.isEmpty()) {
            u = resolveApiPortalUrl(extractProviderHint);
        }

        if (autoExtract) {
            extractSaveKey = saveKey;
            extractWaitForLogin = false;
            extractAttempts = 0;
            extractPending = true;
        }

        if (!u.isEmpty()) {
            openNewTab(u);
        } else if (isInitialCreate) {
            openNewTab(DEFAULT_HOME_URL);
        } else if (autoExtract) {
            startAutonomousApiExtraction(extractProviderHint, saveKey);
        }
    }

    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                tts.setLanguage(new Locale("hi", "IN"));
            }
        });
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#050914"));

        LinearLayout mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);

        // 1. Sleek Top Address Bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), dp(8), dp(8), dp(7));
        topBar.setBackgroundColor(Color.parseColor("#0B1222"));

        LinearLayout urlPill = new LinearLayout(this);
        urlPill.setOrientation(LinearLayout.HORIZONTAL);
        urlPill.setGravity(Gravity.CENTER_VERTICAL);
        urlPill.setPadding(dp(10), dp(2), dp(6), dp(2));
        urlPill.setBackground(pillBg(Color.parseColor("#111C33"), Color.parseColor("#22D3EE"), 18));
        urlPill.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));

        txtLock = new TextView(this);
        txtLock.setText("🌐");
        txtLock.setTextSize(13);
        txtLock.setPadding(0, 0, dp(6), 0);
        urlPill.addView(txtLock);

        edtUrl = new EditText(this);
        edtUrl.setHint("URL या DuckDuckGo सर्च लिखें...");
        edtUrl.setTextColor(Color.WHITE);
        edtUrl.setHintTextColor(Color.parseColor("#64748B"));
        edtUrl.setTextSize(13);
        edtUrl.setSingleLine(true);
        edtUrl.setBackgroundColor(Color.TRANSPARENT);
        edtUrl.setImeOptions(EditorInfo.IME_ACTION_GO);
        edtUrl.setSelectAllOnFocus(true);
        edtUrl.setPadding(0, dp(4), dp(4), dp(4));
        edtUrl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        edtUrl.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                navigateCurrent(edtUrl.getText().toString());
                hideKeyboard();
                return true;
            }
            return false;
        });
        urlPill.addView(edtUrl);

        Button btnMicTop = iconChip("🎙️", Color.parseColor("#131E34"), Color.parseColor("#38BDF8"));
        btnMicTop.setOnClickListener(v -> startVoiceSearchInput());
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        mLp.rightMargin = dp(4);
        urlPill.addView(btnMicTop, mLp);

        Button btnGoTop = iconChip("➜", Color.parseColor("#0F2744"), Color.parseColor("#38BDF8"));
        btnGoTop.setOnClickListener(v -> {
            navigateCurrent(edtUrl.getText().toString());
            hideKeyboard();
        });
        urlPill.addView(btnGoTop, new LinearLayout.LayoutParams(dp(30), dp(28)));
        topBar.addView(urlPill);

        btnShield = iconChip(prefs.isAdBlockEnabled() ? "🛡️" : "🚫", Color.parseColor("#131E34"),
                prefs.isAdBlockEnabled() ? Color.parseColor("#34D399") : Color.parseColor("#94A3B8"));
        btnShield.setOnClickListener(v -> {
            boolean next = !prefs.isAdBlockEnabled();
            prefs.setAdBlockEnabled(next);
            btnShield.setText(next ? "🛡️" : "🚫");
            btnShield.setTextColor(next ? Color.parseColor("#34D399") : Color.parseColor("#94A3B8"));
            Toast.makeText(this, next ? "🛡️ Ad/Tracker Blocker ON" : "Ad Blocker OFF", Toast.LENGTH_SHORT).show();
            BrowserTab ct = getCurrentTab();
            if (ct != null) ct.webView.reload();
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(32), dp(36));
        sLp.leftMargin = dp(4);
        topBar.addView(btnShield, sLp);

        btnDesktop = iconChip("📱", Color.parseColor("#131E34"), Color.parseColor("#CBD5E1"));
        btnDesktop.setOnClickListener(v -> toggleDesktopMode());
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(32), dp(36));
        dLp.leftMargin = dp(4);
        topBar.addView(btnDesktop, dLp);

        btnTabsCount = iconChip("1", Color.parseColor("#131E34"), Color.parseColor("#22D3EE"));
        btnTabsCount.setOnClickListener(v -> openTabsSheet());
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(dp(32), dp(36));
        tLp.leftMargin = dp(4);
        topBar.addView(btnTabsCount, tLp);

        Button btnClose = iconChip("✕", Color.parseColor("#2B111C"), Color.parseColor("#FCA5A5"));
        btnClose.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(32), dp(36));
        cLp.leftMargin = dp(4);
        topBar.addView(btnClose, cLp);

        mainCol.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Glowing Progress Bar
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        mainCol.addView(progressBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        // Collapsible Find-in-Page Bar
        findBar = new LinearLayout(this);
        findBar.setOrientation(LinearLayout.HORIZONTAL);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setPadding(dp(8), dp(5), dp(8), dp(5));
        findBar.setBackgroundColor(Color.parseColor("#0F172A"));
        findBar.setVisibility(View.GONE);

        edtFind = new EditText(this);
        edtFind.setHint("पेज में खोजें...");
        edtFind.setTextColor(Color.WHITE);
        edtFind.setHintTextColor(Color.parseColor("#64748B"));
        edtFind.setTextSize(12.5f);
        edtFind.setSingleLine(true);
        edtFind.setBackground(pillBg(Color.parseColor("#16233B"), Color.parseColor("#334155"), 10));
        edtFind.setPadding(dp(10), dp(5), dp(10), dp(5));
        edtFind.setLayoutParams(new LinearLayout.LayoutParams(0, dp(34), 1f));
        edtFind.setOnEditorActionListener((v, aId, ev) -> {
            BrowserTab t = getCurrentTab();
            if (t != null) t.webView.findAllAsync(edtFind.getText().toString());
            return true;
        });
        findBar.addView(edtFind);

        Button btnFindPrev = iconChip("▲", Color.parseColor("#16233B"), Color.WHITE);
        btnFindPrev.setOnClickListener(v -> {
            BrowserTab t = getCurrentTab();
            if (t != null) {
                t.webView.findAllAsync(edtFind.getText().toString());
                t.webView.findNext(false);
            }
        });
        LinearLayout.LayoutParams fpLp = new LinearLayout.LayoutParams(dp(34), dp(34)); fpLp.leftMargin = dp(5);
        findBar.addView(btnFindPrev, fpLp);

        Button btnFindNext = iconChip("▼", Color.parseColor("#16233B"), Color.WHITE);
        btnFindNext.setOnClickListener(v -> {
            BrowserTab t = getCurrentTab();
            if (t != null) {
                t.webView.findAllAsync(edtFind.getText().toString());
                t.webView.findNext(true);
            }
        });
        LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(dp(34), dp(34)); fnLp.leftMargin = dp(4);
        findBar.addView(btnFindNext, fnLp);

        Button btnFindX = iconChip("✕", Color.parseColor("#2B111C"), Color.parseColor("#FCA5A5"));
        btnFindX.setOnClickListener(v -> {
            findBar.setVisibility(View.GONE);
            BrowserTab t = getCurrentTab();
            if (t != null) t.webView.clearMatches();
        });
        LinearLayout.LayoutParams fxLp = new LinearLayout.LayoutParams(dp(34), dp(34)); fxLp.leftMargin = dp(4);
        findBar.addView(btnFindX, fxLp);
        mainCol.addView(findBar);

        // 2. Quick Bookmarks / Speed-Dial Ribbon
        bookmarksStrip = new HorizontalScrollView(this);
        bookmarksStrip.setHorizontalScrollBarEnabled(false);
        bookmarksStrip.setBackgroundColor(Color.parseColor("#080E1D"));
        bookmarksStrip.setPadding(dp(8), dp(6), dp(8), dp(6));
        LinearLayout bmRow = new LinearLayout(this);
        bmRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] bookmarks = {
                {"🦆 DuckDuckGo", "https://duckduckgo.com"},
                {"📝 Blogger", "https://www.blogger.com"},
                {"💰 AdSense", "https://www.google.com/adsense/start/"},
                {"▲ Vercel", "https://vercel.com"},
                {"🐙 GitHub", "https://github.com"},
                {"📞 Net Call", "https://meet.jit.si/JarvisVoiceRoom"},
                {"▶️ YouTube", "https://m.youtube.com"},
                {"🤖 Jarvis", prefs.getTermuxHttpUrl()}
        };
        for (int i = 0; i < bookmarks.length; i++) {
            final String target = bookmarks[i][1];
            Button b = new Button(this);
            b.setText(bookmarks[i][0]);
            b.setTextSize(11);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setTextColor(Color.parseColor("#E2E8F0"));
            b.setBackground(pillBg(Color.parseColor("#111D35"), Color.parseColor("#29416B"), 14));
            b.setPadding(dp(11), dp(4), dp(11), dp(4));
            b.setMinHeight(0); b.setMinimumHeight(0);
            b.setOnClickListener(v -> navigateCurrent(target));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
            if (i > 0) bLp.leftMargin = dp(6);
            bmRow.addView(b, bLp);
        }
        bookmarksStrip.addView(bmRow);
        mainCol.addView(bookmarksStrip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Optional Google Sign-In Helper Banner (when accounts.google.com blocks embedded WebView)
        googleAuthBanner = new LinearLayout(this);
        googleAuthBanner.setOrientation(LinearLayout.HORIZONTAL);
        googleAuthBanner.setGravity(Gravity.CENTER_VERTICAL);
        googleAuthBanner.setVisibility(View.GONE);
        googleAuthBanner.setPadding(dp(10), dp(6), dp(10), dp(6));
        googleAuthBanner.setBackgroundColor(Color.parseColor("#1E1B4B"));

        TextView tvGAuth = new TextView(this);
        tvGAuth.setText("🔐 Google Sign-In के लिए Chrome Custom Tab खोलें:");
        tvGAuth.setTextColor(Color.parseColor("#E0E7FF"));
        tvGAuth.setTextSize(11.5f);
        tvGAuth.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        googleAuthBanner.addView(tvGAuth);

        Button btnOpenGAuth = iconChip("Open Sign-In", Color.parseColor("#06B6D4"), Color.BLACK);
        btnOpenGAuth.setPadding(dp(10), 0, dp(10), 0);
        btnOpenGAuth.setOnClickListener(v -> {
            BrowserTab t = getCurrentTab();
            if (t != null && t.url != null) openInCustomTab(t.url);
        });
        googleAuthBanner.addView(btnOpenGAuth, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));
        mainCol.addView(googleAuthBanner);

        // 3. Multi-Tab WebView Host
        webContainer = new FrameLayout(this);
        webContainer.setBackgroundColor(Color.parseColor("#050914"));
        mainCol.addView(webContainer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 4. Sleek Bottom Navigation + AI Assistant Dock
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.setPadding(dp(8), dp(7), dp(8), dp(9));
        bottomBar.setBackgroundColor(Color.parseColor("#0B1222"));

        btnBack = navDockBtn("◀", "#121C32", "#CBD5E1");
        btnBack.setOnClickListener(v -> {
            BrowserTab t = getCurrentTab();
            if (t != null && t.webView.canGoBack()) t.webView.goBack();
        });
        bottomBar.addView(btnBack, new LinearLayout.LayoutParams(0, dp(38), 0.7f));

        btnFwd = navDockBtn("▶", "#121C32", "#CBD5E1");
        btnFwd.setOnClickListener(v -> {
            BrowserTab t = getCurrentTab();
            if (t != null && t.webView.canGoForward()) t.webView.goForward();
        });
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(0, dp(38), 0.7f);
        fLp.leftMargin = dp(5);
        bottomBar.addView(btnFwd, fLp);

        Button btnReload = navDockBtn("↻", "#121C32", "#38BDF8");
        btnReload.setOnClickListener(v -> {
            BrowserTab t = getCurrentTab();
            if (t != null) t.webView.reload();
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, dp(38), 0.7f);
        rLp.leftMargin = dp(5);
        bottomBar.addView(btnReload, rLp);

        Button btnBmToggle = navDockBtn("🔍", "#121C32", "#38BDF8");
        btnBmToggle.setOnClickListener(v -> toggleFindBar());
        LinearLayout.LayoutParams bmLp = new LinearLayout.LayoutParams(0, dp(38), 0.7f);
        bmLp.leftMargin = dp(5);
        bottomBar.addView(btnBmToggle, bmLp);

        Button btnReader = navDockBtn("📖", "#121C32", "#FBBF24");
        btnReader.setOnClickListener(v -> openReaderMode());
        LinearLayout.LayoutParams rdLp = new LinearLayout.LayoutParams(0, dp(38), 0.7f);
        rdLp.leftMargin = dp(5);
        bottomBar.addView(btnReader, rdLp);

        Button btnAi = new Button(this);
        btnAi.setText("✨ Jarvis AI");
        btnAi.setTextColor(Color.WHITE);
        btnAi.setTextSize(12);
        btnAi.setTypeface(Typeface.DEFAULT_BOLD);
        btnAi.setBackground(gradientPill(Color.parseColor("#7C3AED"), Color.parseColor("#06B6D4"), 14));
        btnAi.setPadding(dp(8), 0, dp(8), 0);
        btnAi.setMinHeight(0); btnAi.setMinimumHeight(0);
        btnAi.setOnClickListener(v -> openAiAssistantForPage());
        LinearLayout.LayoutParams aiLp = new LinearLayout.LayoutParams(0, dp(38), 1.7f);
        aiLp.leftMargin = dp(6);
        bottomBar.addView(btnAi, aiLp);

        Button btnCopy = navDockBtn("🔗", "#121C32", "#34D399");
        btnCopy.setOnClickListener(v -> copyCurrentUrl());
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(0, dp(38), 0.7f);
        cpLp.leftMargin = dp(5);
        bottomBar.addView(btnCopy, cpLp);

        mainCol.addView(bottomBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(mainCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildTabsOverlay(root);
        buildReaderOverlay(root);
        buildAiOverlay(root);
        setContentView(root);
    }

    private void buildTabsOverlay(FrameLayout root) {
        tabsOverlay = new FrameLayout(this);
        tabsOverlay.setBackgroundColor(Color.parseColor("#A6020612"));
        tabsOverlay.setVisibility(View.GONE);
        tabsOverlay.setOnClickListener(v -> tabsOverlay.setVisibility(View.GONE));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(14), dp(14), dp(14), dp(16));
        sheet.setBackground(pillBg(Color.parseColor("#0F172A"), Color.parseColor("#22D3EE"), 20));
        sheet.setClickable(true);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView tv = new TextView(this);
        tv.setText("📑 Open Tabs");
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(tv);

        Button btnAddTab = iconChip("+ New Tab", Color.parseColor("#06B6D4"), Color.BLACK);
        btnAddTab.setPadding(dp(10), 0, dp(10), 0);
        btnAddTab.setOnClickListener(v -> {
            tabsOverlay.setVisibility(View.GONE);
            openNewTab(DEFAULT_HOME_URL);
        });
        hdr.addView(btnAddTab, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        sheet.addView(hdr);

        ScrollView sc = new ScrollView(this);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240));
        scLp.topMargin = dp(10);
        tabsListBox = new LinearLayout(this);
        tabsListBox.setOrientation(LinearLayout.VERTICAL);
        sc.addView(tabsListBox);
        sheet.addView(sc, scLp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.setMargins(dp(12), dp(12), dp(12), dp(16));
        tabsOverlay.addView(sheet, lp);
        root.addView(tabsOverlay);
    }

    private void buildAiOverlay(FrameLayout root) {
        aiOverlay = new FrameLayout(this);
        aiOverlay.setBackgroundColor(Color.parseColor("#A6020612"));
        aiOverlay.setVisibility(View.GONE);
        aiOverlay.setOnClickListener(v -> aiOverlay.setVisibility(View.GONE));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(14), dp(14), dp(14), dp(16));
        sheet.setBackground(pillBg(Color.parseColor("#0D1529"), Color.parseColor("#A855F7"), 22));
        sheet.setClickable(true);

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView tv = new TextView(this);
        tv.setText("✨ Jarvis Browser AI & AGY");
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(tv);

        Button btnExtractHdr = iconChip("🔑 API", Color.parseColor("#065F46"), Color.parseColor("#6EE7B7"));
        btnExtractHdr.setPadding(dp(8), 0, dp(8), 0);
        btnExtractHdr.setOnClickListener(v -> {
            aiOverlay.setVisibility(View.GONE);
            startAutonomousApiExtraction("", true);
        });
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        exLp.rightMargin = dp(6);
        hdr.addView(btnExtractHdr, exLp);

        Button btnSpeak = iconChip("🔊 Speak", Color.parseColor("#16233B"), Color.parseColor("#38BDF8"));
        btnSpeak.setPadding(dp(8), 0, dp(8), 0);
        btnSpeak.setOnClickListener(v -> speakAiText(lastAiReplyText));
        hdr.addView(btnSpeak, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)));

        Button btnHide = iconChip("✕", Color.parseColor("#2B111C"), Color.parseColor("#FCA5A5"));
        btnHide.setOnClickListener(v -> aiOverlay.setVisibility(View.GONE));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(30), dp(30));
        hLp.leftMargin = dp(6);
        hdr.addView(btnHide, hLp);
        sheet.addView(hdr);

        txtAiPageBadge = new TextView(this);
        txtAiPageBadge.setTextColor(Color.parseColor("#38BDF8"));
        txtAiPageBadge.setTextSize(11);
        txtAiPageBadge.setSingleLine(true);
        txtAiPageBadge.setEllipsize(TextUtils.TruncateAt.END);
        txtAiPageBadge.setPadding(0, dp(6), 0, dp(6));
        sheet.addView(txtAiPageBadge);

        ScrollView outSc = new ScrollView(this);
        outSc.setBackground(pillBg(Color.parseColor("#060B17"), Color.parseColor("#1E3354"), 12));
        LinearLayout.LayoutParams outLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(155));
        outLp.bottomMargin = dp(8);
        txtAiOutput = new TextView(this);
        txtAiOutput.setTextColor(Color.parseColor("#E2E8F0"));
        txtAiOutput.setTextSize(12.5f);
        txtAiOutput.setPadding(dp(10), dp(8), dp(10), dp(8));
        txtAiOutput.setText("Is khule page ke baare mein poochho, summarize karwao, ya seedhe AGY / Long Mission ko bhejo!");
        outSc.addView(txtAiOutput);
        sheet.addView(outSc, outLp);

        edtAiPrompt = new EditText(this);
        edtAiPrompt.setHint("Is page par kya help chahiye? (optional)");
        edtAiPrompt.setTextColor(Color.WHITE);
        edtAiPrompt.setHintTextColor(Color.parseColor("#64748B"));
        edtAiPrompt.setTextSize(12.5f);
        edtAiPrompt.setPadding(dp(10), dp(8), dp(10), dp(8));
        edtAiPrompt.setBackground(pillBg(Color.parseColor("#0A1224"), Color.parseColor("#334155"), 12));
        LinearLayout.LayoutParams epLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        epLp.bottomMargin = dp(8);
        sheet.addView(edtAiPrompt, epLp);

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        Button bSum = iconChip("📝 Summarize", Color.parseColor("#0E7490"), Color.WHITE);
        bSum.setOnClickListener(v -> runPageAi("summarize"));
        actRow.addView(bSum, new LinearLayout.LayoutParams(0, dp(36), 1f));

        Button bAgy = iconChip("🪐 Ask AGY", Color.parseColor("#6D28D9"), Color.WHITE);
        bAgy.setOnClickListener(v -> runPageAi("agy"));
        LinearLayout.LayoutParams bAgyLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        bAgyLp.leftMargin = dp(6);
        actRow.addView(bAgy, bAgyLp);

        Button bMis = iconChip("🧠 Long Mission", Color.parseColor("#047857"), Color.WHITE);
        bMis.setOnClickListener(v -> runPageAi("mission"));
        LinearLayout.LayoutParams bMisLp = new LinearLayout.LayoutParams(0, dp(36), 1.15f);
        bMisLp.leftMargin = dp(6);
        actRow.addView(bMis, bMisLp);
        sheet.addView(actRow);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.setMargins(dp(10), dp(10), dp(10), dp(14));
        aiOverlay.addView(sheet, lp);
        root.addView(aiOverlay);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void openNewTab(String initialUrl) {
        BrowserTab tab = new BrowserTab();
        tab.url = (initialUrl == null || initialUrl.isEmpty()) ? DEFAULT_HOME_URL : initialUrl;

        WebView wv = new WebView(this);
        wv.setBackgroundColor(Color.WHITE);
        wv.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString(MOBILE_UA);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(wv, true);

        wv.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
                req.setMimeType(mimeType);
                req.addRequestHeader("User-Agent", userAgent);
                req.setTitle(fileName);
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (dm != null) {
                    dm.enqueue(req);
                    Toast.makeText(this, "⬇️ डाउनलोड शुरू: " + fileName, Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, "Download error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    try { request.grant(request.getResources()); } catch (Exception ignored) {}
                });
            }

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (getCurrentTab() == tab && progressBar != null) {
                    progressBar.setProgress(newProgress);
                    progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !title.trim().isEmpty()) {
                    tab.title = title.trim();
                }
            }
        });

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (prefs.isAdBlockEnabled() && request != null && request.getUrl() != null) {
                    String host = request.getUrl().getHost();
                    if (host != null && isAdHost(host.toLowerCase(Locale.US))) {
                        adsBlockedCount++;
                        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleExternalSchemes(request.getUrl() != null ? request.getUrl().toString() : "");
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleExternalSchemes(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (url != null) tab.url = url;
                if (getCurrentTab() == tab) syncChromeFromTab(tab);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
                if (url != null) tab.url = url;
                if (view.getTitle() != null && !view.getTitle().trim().isEmpty()) {
                    tab.title = view.getTitle().trim();
                }
                if (getCurrentTab() == tab) syncChromeFromTab(tab);
                if (getCurrentTab() == tab) {
                    if (extractWaitForLogin && url != null && !isLikelyAuthUrl(url)) {
                        extractWaitForLogin = false;
                        extractPending = true;
                        extractAttempts = 0;
                    }
                    if (extractPending) {
                        uiHandler.removeCallbacks(extractStepRunnable);
                        uiHandler.postDelayed(extractStepRunnable, 850L);
                    }
                }
            }
        });

        tab.webView = wv;
        tabs.add(tab);
        switchToTab(tabs.size() - 1);
        wv.loadUrl(tab.url);
    }

    private void switchToTab(int idx) {
        if (idx < 0 || idx >= tabs.size()) return;
        activeTabIdx = idx;
        webContainer.removeAllViews();
        BrowserTab t = tabs.get(idx);
        webContainer.addView(t.webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        syncChromeFromTab(t);
    }

    private void syncChromeFromTab(BrowserTab t) {
        if (t == null) return;
        if (edtUrl != null && !edtUrl.hasFocus()) {
            edtUrl.setText(t.url);
        }
        if (txtLock != null) {
            txtLock.setText(t.url != null && t.url.startsWith("https://") ? "🔒" : "🌐");
        }
        if (btnDesktop != null) {
            btnDesktop.setText(t.desktopMode ? "🖥️" : "📱");
            btnDesktop.setTextColor(t.desktopMode ? Color.parseColor("#22D3EE") : Color.parseColor("#CBD5E1"));
        }
        if (btnTabsCount != null) {
            btnTabsCount.setText(String.valueOf(tabs.size()));
        }
        if (btnBack != null) btnBack.setAlpha(t.webView.canGoBack() ? 1f : 0.45f);
        if (btnFwd != null) btnFwd.setAlpha(t.webView.canGoForward() ? 1f : 0.45f);
        if (googleAuthBanner != null) {
            boolean isGoogleSignIn = t.url != null && (t.url.contains("accounts.google.com") || t.url.contains("disallowed_useragent"));
            googleAuthBanner.setVisibility(isGoogleSignIn ? View.VISIBLE : View.GONE);
        }
    }

    private void openTabsSheet() {
        tabsListBox.removeAllViews();
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            BrowserTab t = tabs.get(i);
            boolean cur = (i == activeTabIdx);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(8), dp(8));
            row.setBackground(pillBg(
                    cur ? Color.parseColor("#162544") : Color.parseColor("#0A1120"),
                    cur ? Color.parseColor("#22D3EE") : Color.parseColor("#1E2E4A"), 12));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = dp(6);
            row.setOnClickListener(v -> {
                tabsOverlay.setVisibility(View.GONE);
                switchToTab(idx);
            });

            LinearLayout txtCol = new LinearLayout(this);
            txtCol.setOrientation(LinearLayout.VERTICAL);
            txtCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView tvT = new TextView(this);
            tvT.setText((t.title == null || t.title.isEmpty()) ? "Tab " + (idx + 1) : t.title);
            tvT.setTextColor(Color.WHITE);
            tvT.setTextSize(13);
            tvT.setTypeface(Typeface.DEFAULT_BOLD);
            tvT.setSingleLine(true);
            tvT.setEllipsize(TextUtils.TruncateAt.END);
            txtCol.addView(tvT);

            TextView tvU = new TextView(this);
            tvU.setText(t.url);
            tvU.setTextColor(Color.parseColor("#38BDF8"));
            tvU.setTextSize(10.5f);
            tvU.setSingleLine(true);
            tvU.setEllipsize(TextUtils.TruncateAt.END);
            txtCol.addView(tvU);
            row.addView(txtCol);

            Button btnDel = iconChip("✕", Color.parseColor("#2B111C"), Color.parseColor("#FCA5A5"));
            btnDel.setOnClickListener(v -> closeTabAt(idx));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(30), dp(30));
            dLp.leftMargin = dp(6);
            row.addView(btnDel, dLp);
            tabsListBox.addView(row, rLp);
        }
        tabsOverlay.setVisibility(View.VISIBLE);
    }

    private void closeTabAt(int idx) {
        if (idx < 0 || idx >= tabs.size()) return;
        BrowserTab removed = tabs.remove(idx);
        try { removed.webView.destroy(); } catch (Exception ignored) {}
        if (tabs.isEmpty()) {
            tabsOverlay.setVisibility(View.GONE);
            openNewTab(DEFAULT_HOME_URL);
            return;
        }
        int nextIdx = Math.min(activeTabIdx, tabs.size() - 1);
        if (idx < activeTabIdx) nextIdx = Math.max(0, activeTabIdx - 1);
        switchToTab(nextIdx);
        openTabsSheet();
    }

    private void navigateCurrent(String rawInput) {
        String u = resolveInputToUrl(rawInput);
        if (u.isEmpty()) return;
        BrowserTab t = getCurrentTab();
        if (t == null) {
            openNewTab(u);
        } else {
            t.webView.loadUrl(u);
        }
    }

    private void toggleDesktopMode() {
        BrowserTab t = getCurrentTab();
        if (t == null) return;
        t.desktopMode = !t.desktopMode;
        t.webView.getSettings().setUserAgentString(t.desktopMode ? DESKTOP_UA : MOBILE_UA);
        syncChromeFromTab(t);
        Toast.makeText(this, t.desktopMode ? "🖥️ Desktop Mode ON" : "📱 Mobile Mode ON", Toast.LENGTH_SHORT).show();
        t.webView.reload();
    }

    private void openAiAssistantForPage() {
        BrowserTab t = getCurrentTab();
        if (t == null) return;
        lastPageTitle = t.title != null ? t.title : "Webpage";
        lastPageUrl = t.url != null ? t.url : "";
        txtAiPageBadge.setText("🌐 " + lastPageTitle + " (" + lastPageUrl + ")");
        aiOverlay.setVisibility(View.VISIBLE);
        t.webView.evaluateJavascript(
                "(function(){try{return JSON.stringify({title:document.title||'',url:location.href||'',text:(document.body?document.body.innerText:'').replace(/\\s+/g,' ').slice(0,3500)});}catch(e){return '{}';}})()",
                val -> {
                    try {
                        String raw = val;
                        if (raw != null && raw.startsWith("\"") && raw.endsWith("\"")) {
                            raw = new JSONObject("{\"v\":" + raw + "}").getString("v");
                        }
                        JSONObject j = new JSONObject(raw == null ? "{}" : raw);
                        if (!j.optString("title", "").isEmpty()) lastPageTitle = j.optString("title");
                        if (!j.optString("url", "").isEmpty()) lastPageUrl = j.optString("url");
                        lastPageText = j.optString("text", "");
                        txtAiPageBadge.setText("🌐 " + lastPageTitle);
                    } catch (Exception ignored) {}
                });
    }

    private void runPageAi(String mode) {
        String userNote = edtAiPrompt != null ? edtAiPrompt.getText().toString().trim() : "";
        String pageContext = "Webpage Title: " + lastPageTitle + "\nURL: " + lastPageUrl + "\nVisible Text:\n" + lastPageText;
        String taskPrompt;
        if ("summarize".equals(mode)) {
            taskPrompt = "Summarize this open webpage cleanly in simple Hinglish/Hindi and answer: "
                    + (userNote.isEmpty() ? "What are the main points and next action here?" : userNote)
                    + "\n\n" + pageContext;
            txtAiOutput.setText("⚡ Jarvis page padh raha hai...");
        } else if ("mission".equals(mode)) {
            taskPrompt = (userNote.isEmpty()
                    ? ("Analyze this webpage and work on the goal described here with AGY: " + lastPageTitle)
                    : userNote) + "\n\nPage Context:\n" + pageContext;
            txtAiOutput.setText("🧠 Long Autonomous Mission (Jarvis ↔ AGY) shuru ho raha hai...");
        } else {
            taskPrompt = (userNote.isEmpty() ? "Explain or help me with this webpage:" : userNote) + "\n\n" + pageContext;
            txtAiOutput.setText("🪐 AntiGravity (agy) se baat ho rahi hai...");
        }

        aiExecutor.execute(() -> {
            try {
                String baseUrl = prefs.getTermuxHttpUrl();
                HttpJson.Resp resp;
                if ("mission".equals(mode)) {
                    JSONObject body = new JSONObject()
                            .put("goal", taskPrompt)
                            .put("cwd", "home")
                            .put("maxRounds", 4);
                    resp = HttpJson.postJson(baseUrl + "/api/missions/start", null, body.toString(), 15000);
                } else if ("agy".equals(mode)) {
                    JSONObject body = new JSONObject()
                            .put("prompt", taskPrompt)
                            .put("model", prefs.getAgyModel())
                            .put("effort", prefs.getAgyEffort());
                    resp = HttpJson.postJson(baseUrl + "/api/antigravity/voice-chat", null, body.toString(), 180000);
                } else {
                    JSONObject body = new JSONObject().put("prompt", taskPrompt);
                    resp = HttpJson.postJson(baseUrl + "/api/chat", null, body.toString(), 60000);
                }

                String reply;
                if (resp.ok && resp.body != null) {
                    JSONObject rj = new JSONObject(resp.body);
                    reply = rj.optString("spokenContent",
                            rj.optString("answer",
                                    rj.optString("content",
                                            rj.optString("message", resp.body))));
                } else {
                    // Direct in-APK AI fallback when jarvis-core (8080) is offline!
                    AiProviderClient.ChatResult fb = AiProviderClient.generateChatReply(
                            this, prefs,
                            "You are J.A.R.V.I.S., created and developed by Israil, inside the browser. Answer smartly and concisely in Hindi/Hinglish.",
                            new ArrayList<JSONObject>(), taskPrompt, null);
                    reply = fb.ok && fb.text != null && !fb.text.isEmpty()
                            ? fb.text
                            : ("Termux Core (8080) offline: " + resp.error + (fb.error != null ? " | Fallback: " + fb.error : ""));
                }
                final String finalReply = reply;
                lastAiReplyText = finalReply;
                runOnUiThread(() -> txtAiOutput.setText(finalReply));
            } catch (Exception e) {
                runOnUiThread(() -> txtAiOutput.setText("AI error: " + e.getMessage()));
            }
        });
    }

    private void speakAiText(String text) {
        if (!ttsReady || tts == null || text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "पहले AI जवाब आने दें", Toast.LENGTH_SHORT).show();
            return;
        }
        String clean = text.replaceAll("[#*_`>|]+", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() > 2400) clean = clean.substring(0, 2400);
        boolean hi = clean.codePoints().anyMatch(cp -> cp >= 0x0900 && cp <= 0x097F);
        tts.setLanguage(hi ? new Locale("hi", "IN") : new Locale("en", "IN"));
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "mini_browser_tts");
    }

    private boolean handleExternalSchemes(String url) {
        if (url == null || url.isEmpty()) return false;
        if (url.startsWith("http://") || url.startsWith("https://")) return false;
        try {
            Intent i;
            if (url.startsWith("intent://")) {
                i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            } else {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Link handler unavailable", Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void openInCustomTab(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            Bundle extras = new Bundle();
            if (Build.VERSION.SDK_INT >= 18) {
                extras.putBinder("android.support.customtabs.extra.SESSION", null);
            }
            extras.putInt("android.support.customtabs.extra.TOOLBAR_COLOR", Color.parseColor("#0F172A"));
            i.putExtras(extras);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Custom Tab error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void copyCurrentUrl() {
        BrowserTab t = getCurrentTab();
        if (t == null || t.url == null) return;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("URL", t.url));
                Toast.makeText(this, "🔗 URL कॉपी हो गया!", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception ignored) {}
    }

    private final Runnable extractStepRunnable = this::stepAutonomousApiExtract;

    public static String resolveApiPortalUrl(String rawProviderOrUrl) {
        String s = rawProviderOrUrl == null ? "" : rawProviderOrUrl.trim();
        String low = s.toLowerCase(Locale.US);
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        if (low.contains("aistudio") || low.contains("gemini") || low.contains("google ai")) return "https://aistudio.google.com/app/apikey";
        if (low.contains("groq")) return "https://console.groq.com/keys";
        if (low.contains("openrouter")) return "https://openrouter.ai/settings/keys";
        if (low.contains("github")) return "https://github.com/settings/tokens";
        if (low.contains("vercel")) return "https://vercel.com/account/tokens";
        if (low.contains("openai") || low.contains("chatgpt")) return "https://platform.openai.com/api-keys";
        if (low.contains("deepseek")) return "https://platform.deepseek.com/api_keys";
        if (low.contains("huggingface") || low.equals("hf")) return "https://huggingface.co/settings/tokens";
        if (low.contains("elevenlabs") || low.contains("11labs")) return "https://elevenlabs.io/app/settings/api-keys";
        if (low.contains("cerebras")) return "https://cloud.cerebras.ai/";
        if (low.contains("nvidia") || low.contains("nim")) return "https://build.nvidia.com/explore/discover";
        if (low.contains("mistral")) return "https://console.mistral.ai/api-keys/";
        if (low.contains("anthropic") || low.contains("claude")) return "https://console.anthropic.com/settings/keys";
        if (low.contains("perplexity") || low.contains("pplx")) return "https://www.perplexity.ai/settings/api";
        if (low.contains("together")) return "https://api.together.xyz/settings/api-keys";
        if (low.contains("pexels")) return "https://www.pexels.com/api/new/";
        if (low.contains("pixabay")) return "https://pixabay.com/api/docs/";
        if (low.contains("replicate")) return "https://replicate.com/account/api-tokens";
        if (low.contains("fal")) return "https://fal.ai/dashboard/keys";
        if (low.contains("wireflow")) return "https://www.wireflow.ai/";
        if (low.contains("wavespeed")) return "https://wavespeed.ai/";
        if (low.contains("minimax") || low.contains("hailuo")) return "https://platform.minimax.io/";
        if (low.contains("302")) return "https://302.ai/";
        if (low.contains("piapi")) return "https://piapi.ai/workspace";
        if (low.contains("eachlabs")) return "https://www.eachlabs.ai/";
        if (low.contains("kie")) return "https://kie.ai/api-key";
        if (low.contains("luma")) return "https://lumalabs.ai/dream-machine/api/keys";
        if (low.contains("pollinations")) return "https://enter.pollinations.ai/keys";
        if (!s.contains(" ") && s.contains(".")) return "https://" + s;
        return "";
    }

    public static String guessProviderFromUrlOrText(String hint, String url, String key) {
        String combined = ((hint == null ? "" : hint) + " " + (url == null ? "" : url)).toLowerCase(Locale.US);
        if (key != null) {
            if (key.startsWith("AIza") || key.startsWith("AQ.")) return "gemini";
            if (key.startsWith("gsk_")) return "groq";
            if (key.startsWith("sk-or-v1-")) return "openrouter";
            if (key.startsWith("github_pat_") || key.startsWith("ghp_")) return "github";
            if (key.startsWith("vck_")) return "vercel";
            if (key.startsWith("hf_")) return "huggingface";
            if (key.startsWith("nvapi-")) return "nvidia";
            if (key.startsWith("csk-")) return "cerebras";
            if (key.startsWith("sk-ant-")) return "anthropic";
            if (key.startsWith("pplx-")) return "perplexity";
            if (key.startsWith("r8_")) return "replicate";
            if (key.startsWith("wsk_live_")) return "wavespeed";
            if (key.startsWith("smk_")) return "eachlabs";
            if (key.startsWith("luma-api-")) return "luma";
            if (key.startsWith("sk-api-")) return "minimax";
            if (key.startsWith("fal_") || key.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}:[0-9a-fA-F]{20,}")) return "fal";
            if (key.startsWith("sk_")) return combined.contains("eleven") ? "elevenlabs" : "elevenlabs";
            if (key.startsWith("sk-proj-")) return "openai";
            if (key.startsWith("sk-") && combined.contains("wireflow")) return "wireflow";
            if (key.startsWith("sk-") && combined.contains("302")) return "302ai";
        }
        if (combined.contains("wireflow")) return "wireflow";
        if (combined.contains("wavespeed")) return "wavespeed";
        if (combined.contains("minimax") || combined.contains("hailuo")) return "minimax";
        if (combined.contains("302.ai") || combined.contains("302ai")) return "302ai";
        if (combined.contains("piapi")) return "piapi";
        if (combined.contains("eachlabs")) return "eachlabs";
        if (combined.contains("kie.ai") || combined.contains(" kie ")) return "kie";
        if (combined.contains("luma")) return "luma";
        if (combined.contains("aistudio") || combined.contains("gemini") || combined.contains("makersuite")) return "gemini";
        if (combined.contains("groq")) return "groq";
        if (combined.contains("openrouter")) return "openrouter";
        if (combined.contains("github")) return "github";
        if (combined.contains("vercel")) return "vercel";
        if (combined.contains("elevenlabs")) return "elevenlabs";
        if (combined.contains("deepseek")) return "deepseek";
        if (combined.contains("huggingface")) return "huggingface";
        if (combined.contains("cerebras")) return "cerebras";
        if (combined.contains("nvidia")) return "nvidia";
        if (combined.contains("mistral")) return "mistral";
        if (combined.contains("anthropic")) return "anthropic";
        if (combined.contains("pexels")) return "pexels";
        if (combined.contains("pixabay")) return "pixabay";
        if (combined.contains("replicate")) return "replicate";
        if (combined.contains("fal.ai") || combined.contains(" fal ")) return "fal";
        if (combined.contains("pollinations")) return "pollinations";
        if (combined.contains("openai")) return "openai";
        if (combined.contains("together")) return "together";
        return "custom";
    }

    private static final Pattern[] API_KEY_PATTERNS = new Pattern[]{
            Pattern.compile("\\b(AIza[0-9A-Za-z_-]{33,})\\b"),
            Pattern.compile("\\b(AQ\\.[0-9A-Za-z_-]{40,})\\b"),
            Pattern.compile("\\b(sk-or-v1-[0-9A-Za-z]{40,})\\b"),
            Pattern.compile("\\b(gsk_[0-9A-Za-z]{36,})\\b"),
            Pattern.compile("\\b((?:github_pat|ghp|gho)_[0-9A-Za-z_]{25,})\\b"),
            Pattern.compile("\\b(vck_[0-9A-Za-z]{20,})\\b"),
            Pattern.compile("\\b(sk-ant-[0-9A-Za-z_-]{24,})\\b"),
            Pattern.compile("\\b(sk-(?:proj-)?[0-9A-Za-z_-]{24,})\\b"),
            Pattern.compile("\\b(sk_[0-9A-Za-z]{24,})\\b"),
            Pattern.compile("\\b(hf_[0-9A-Za-z]{20,})\\b"),
            Pattern.compile("\\b(nvapi-[0-9A-Za-z_-]{20,})\\b"),
            Pattern.compile("\\b(csk-[0-9A-Za-z_-]{20,})\\b"),
            Pattern.compile("\\b(pplx-[0-9A-Za-z]{20,})\\b"),
            Pattern.compile("\\b(r8_[0-9A-Za-z]{20,})\\b"),
            Pattern.compile("\\b(wsk_live_[0-9A-Za-z_-]{16,})\\b"),
            Pattern.compile("\\b(smk_[0-9A-Za-z_-]{16,})\\b"),
            Pattern.compile("\\b(luma-api-[0-9A-Za-z_-]{16,})\\b"),
            Pattern.compile("\\b(sk-api-[0-9A-Za-z_-]{24,})\\b"),
            Pattern.compile("\\b(fal_[0-9A-Za-z_:-]{16,}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}:[0-9a-fA-F]{20,})\\b")
    };

    public static String findValidKeyInText(String text) {
        if (text == null || text.isEmpty()) return "";
        for (Pattern pat : API_KEY_PATTERNS) {
            Matcher m = pat.matcher(text);
            while (m.find()) {
                String k = m.group(1);
                if (k == null) continue;
                String low = k.toLowerCase(Locale.US);
                if (k.contains("...") || k.contains("…") || k.contains("***") || k.contains("•••")
                        || low.contains("example") || low.contains("placeholder") || low.contains("xxxx")) {
                    continue;
                }
                return k;
            }
        }
        return "";
    }

    private static boolean isLikelyAuthUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        return u.contains("accounts.google.com") || u.contains("/login") || u.contains("/signin")
                || u.contains("/sign-in") || u.contains("/auth/") || u.contains("/oauth");
    }

    public static boolean triggerExtractOnActiveBrowser(Context ctx, String providerHint, boolean saveKey) {
        MiniBrowserActivity act = activeInstance;
        if (act == null || act.isFinishing() || act.isDestroyed()) return false;
        act.runOnUiThread(() -> act.startAutonomousApiExtraction(providerHint, saveKey));
        return true;
    }

    public void startAutonomousApiExtraction(String providerHint, boolean saveKey) {
        if (providerHint != null && !providerHint.trim().isEmpty()) {
            extractProviderHint = providerHint.trim();
        }
        extractSaveKey = saveKey;
        extractWaitForLogin = false;
        extractAttempts = 0;
        extractPending = true;
        Toast.makeText(this, "🔑 पेज स्कैन करके API Key निकाली जा रही है...", Toast.LENGTH_SHORT).show();
        uiHandler.removeCallbacks(extractStepRunnable);
        uiHandler.postDelayed(extractStepRunnable, 450L);
    }

    private String readClipboardKeyCandidate() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (cs != null) {
                    String found = findValidKeyInText(cs.toString());
                    if (!found.isEmpty()) return found;
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private void stepAutonomousApiExtract() {
        if (!extractPending || isFinishing() || isDestroyed()) return;
        BrowserTab t = getCurrentTab();
        if (t == null || t.webView == null) {
            extractPending = false;
            return;
        }
        extractAttempts++;
        final String curUrl = t.url != null ? t.url : "";
        String js =
                "(function(){try{" +
                "var txt=(document.body?document.body.innerText:'')||'';" +
                "var low=txt.toLowerCase();" +
                "var href=(location.href||'').toLowerCase();" +
                "var hasCaptcha=!!document.querySelector('iframe[src*=\"turnstile\"],iframe[src*=\"recaptcha\"],iframe[src*=\"hcaptcha\"],.g-recaptcha,.cf-turnstile,#cf-turnstile')" +
                " || low.indexOf('verify you are human')>=0 || low.indexOf('complete the security check')>=0;" +
                "var hasPwd=!!document.querySelector('input[type=\"password\"],input[name=\"password\"],input[autocomplete=\"one-time-code\"]');" +
                "var isLoginPage=hasPwd || href.indexOf('accounts.google.com')>=0 || ((href.indexOf('/login')>=0 || href.indexOf('/signin')>=0 || href.indexOf('/sign-in')>=0) && low.indexOf('api key')<0);" +
                "if(hasCaptcha || isLoginPage){return JSON.stringify({gate:hasCaptcha?'captcha':'login',url:location.href});}" +
                "var blobs=[txt];" +
                "document.querySelectorAll('input,textarea,code,pre,[data-clipboard-text],[data-copy]').forEach(function(el){" +
                "var v=el.value||el.getAttribute('data-clipboard-text')||el.getAttribute('data-copy')||el.innerText||'';" +
                "if(v) blobs.push(v);" +
                "});" +
                "var joined=blobs.join(' \\n ');" +
                "var pats=[/\\b(AIza[0-9A-Za-z_-]{33,})\\b/,/\\b(AQ\\.[0-9A-Za-z_-]{40,})\\b/,/\\b(sk-or-v1-[0-9A-Za-z]{40,})\\b/,/\\b(gsk_[0-9A-Za-z]{36,})\\b/,/\\b((?:github_pat|ghp|gho)_[0-9A-Za-z_]{25,})\\b/,/\\b(vck_[0-9A-Za-z]{20,})\\b/,/\\b(sk-ant-[0-9A-Za-z_-]{24,})\\b/,/\\b(sk-(?:proj-)?[0-9A-Za-z_-]{24,})\\b/,/\\b(sk_[0-9A-Za-z]{24,})\\b/,/\\b(hf_[0-9A-Za-z]{20,})\\b/,/\\b(nvapi-[0-9A-Za-z_-]{20,})\\b/,/\\b(csk-[0-9A-Za-z_-]{20,})\\b/,/\\b(pplx-[0-9A-Za-z]{20,})\\b/,/\\b(r8_[0-9A-Za-z]{20,})\\b/,/\\b(wsk_live_[0-9A-Za-z_-]{16,})\\b/,/\\b(smk_[0-9A-Za-z_-]{16,})\\b/,/\\b(luma-api-[0-9A-Za-z_-]{16,})\\b/,/\\b(sk-api-[0-9A-Za-z_-]{24,})\\b/,/\\b(fal_[0-9A-Za-z_:-]{16,})\\b/];" +
                "for(var i=0;i<pats.length;i++){var m=joined.match(pats[i]);if(m&&m[1]&&m[1].indexOf('...')<0&&m[1].indexOf('***')<0&&m[1].indexOf('•••')<0){return JSON.stringify({key:m[1],url:location.href});}}" +
                "var nameInp=Array.from(document.querySelectorAll('input[type=\"text\"],input:not([type])')).find(function(inp){" +
                "var ph=((inp.placeholder||'')+' '+(inp.getAttribute('aria-label')||'')+' '+(inp.name||'')).toLowerCase();" +
                "var r=inp.getBoundingClientRect();" +
                "return r.width>40 && r.height>14 && !inp.value && (ph.indexOf('name')>=0||ph.indexOf('label')>=0||ph.indexOf('note')>=0||ph.indexOf('key')>=0);" +
                "});" +
                "if(nameInp){nameInp.focus();var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');if(d&&d.set)d.set.call(nameInp,'Jarvis-Auto');else nameInp.value='Jarvis-Auto';nameInp.dispatchEvent(new Event('input',{bubbles:true}));nameInp.dispatchEvent(new Event('change',{bubbles:true}));}" +
                "var btns=Array.from(document.querySelectorAll('button,a,[role=\"button\"]')).filter(function(b){" +
                "var r=b.getBoundingClientRect();return r.width>10&&r.height>10&&getComputedStyle(b).visibility!=='hidden'&&!b.disabled;" +
                "});" +
                "var bad=/delete|revoke|remove|pay|billing|buy|upgrade|cancel|captcha|human|robot|logout|sign\\s*out/;" +
                "var rules=[" +
                "{tag:'copy',re:/\\bcopy\\b|\\bcopy\\s*key\\b|\\bcopy\\s*token\\b/}," +
                "{tag:'reveal',re:/\\breveal\\b|\\bshow\\s*key\\b|\\bview\\s*key\\b/}," +
                "{tag:'create',re:/create\\s*api\\s*key|create\\s*new\\s*secret|generate\\s*(new\\s*)?(token|key)|get\\s*api\\s*key|new\\s*api\\s*key|create\\s*secret\\s*key|\\bcreate\\s*key\\b/}," +
                "{tag:'submit',re:/^create$|^generate$|^submit$|^confirm$/}," +
                "{tag:'nav',re:/\\bapi\\s*keys?\\b|\\btokens?\\b|\\bdeveloper\\b/}" +
                "];" +
                "for(var ri=0;ri<rules.length;ri++){var hit=btns.find(function(b){var tx=((b.innerText||'')+' '+(b.getAttribute('aria-label')||'')+' '+(b.title||'')).trim().toLowerCase();return tx.length<64&&!bad.test(tx)&&rules[ri].re.test(tx);});" +
                "if(hit){hit.scrollIntoView({block:'center'});hit.click();return JSON.stringify({clicked:rules[ri].tag,label:(hit.innerText||hit.getAttribute('aria-label')||rules[ri].tag).trim().slice(0,40),url:location.href});}}" +
                "return JSON.stringify({none:true,url:location.href});" +
                "}catch(e){return JSON.stringify({err:String(e)});}})()";

        t.webView.evaluateJavascript(js, val -> {
            try {
                String raw = val;
                if (raw != null && raw.startsWith("\"") && raw.endsWith("\"")) {
                    raw = new JSONObject("{\"v\":" + raw + "}").getString("v");
                }
                JSONObject res = new JSONObject((raw == null || raw.isEmpty()) ? "{}" : raw);
                String gate = res.optString("gate", "");
                if ("captcha".equals(gate) || "login".equals(gate)) {
                    extractPending = false;
                    extractWaitForLogin = true;
                    String msg = "captcha".equals(gate)
                            ? "⚠️ वेबसाइट पर CAPTCHA / Human Verification है — कृपया स्क्रीन पर वेरिफ़ाई पूरा करें, उसके बाद मैं अपने-आप API Key निकाल लूँगा।"
                            : "🔐 पहले वेबसाइट पर अपना अकाउंट लॉगिन कर लें — लॉगिन होते ही मैं अपने-आप API Key निकाल कर सेव कर लूँगा!";
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                    JarvisForegroundService.speakFromBrowser(msg);
                    return;
                }

                String pageUrl = res.optString("url", curUrl);
                String key = res.optString("key", "");
                if (key.isEmpty() && "copy".equals(res.optString("clicked", ""))) {
                    // Copy triggers async browser clipboard write; read clipboard cleanly in 350ms
                    uiHandler.postDelayed(() -> {
                        String clipKey = readClipboardKeyCandidate();
                        if (!clipKey.isEmpty()) {
                            finishExtractedKey(pageUrl, clipKey);
                        } else if (extractAttempts < 6) {
                            uiHandler.postDelayed(extractStepRunnable, 1200L);
                        } else {
                            finishExtractIncomplete();
                        }
                    }, 350L);
                    return;
                }
                if (!key.isEmpty()) {
                    finishExtractedKey(pageUrl, key);
                    return;
                }
                if (!res.optString("clicked", "").isEmpty()) {
                    String lbl = res.optString("label", "button");
                    Toast.makeText(this, "🤖 ब्राउज़र स्टेप (" + extractAttempts + "): " + lbl, Toast.LENGTH_SHORT).show();
                    if (extractAttempts < 6) {
                        uiHandler.postDelayed(extractStepRunnable, 1500L);
                        return;
                    }
                }
            } catch (Exception ignored) {}

            // Final check of clipboard before giving up
            String clipKey = readClipboardKeyCandidate();
            if (!clipKey.isEmpty()) {
                finishExtractedKey(curUrl, clipKey);
            } else {
                finishExtractIncomplete();
            }
        });
    }

    private void finishExtractedKey(String pageUrl, String key) {
        extractPending = false;
        extractWaitForLogin = false;
        String prov = guessProviderFromUrlOrText(extractProviderHint, pageUrl, key);
        if (extractSaveKey) {
            String msg = JarvisForegroundService.saveExtractedApiKey(this, prov, pageUrl, key);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            JarvisForegroundService.speakFromBrowser(msg);
        } else {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("API Key", key));
            } catch (Exception ignored) {}
            String msg = "✅ " + prov.toUpperCase(Locale.US) + " की API Key क्लिपबोर्ड पर कॉपी हो गई है।";
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            JarvisForegroundService.speakFromBrowser(msg);
        }
    }

    private void finishExtractIncomplete() {
        extractPending = false;
        String msg = "🌐 वेबसाइट खुली है पर अनमास्क्ड API Key नहीं दिखी — अगर साइन-इन या 'Create key' पॉपअप बाकी हो तो पूरा करें, या दुबारा 'api nikal' बोलें।";
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        JarvisForegroundService.speakFromBrowser(msg);
    }

    private String resolveInputToUrl(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        if (!s.contains(" ") && (s.contains(".") || s.startsWith("localhost") || s.startsWith("127.0.0.1"))) {
            return (s.startsWith("localhost") || s.startsWith("127.0.0.1")) ? ("http://" + s) : ("https://" + s);
        }
        return "https://duckduckgo.com/?q=" + Uri.encode(s);
    }

    private static boolean isAdHost(String host) {
        if (AD_HOSTS.contains(host)) return true;
        for (String bad : AD_HOSTS) {
            if (host.endsWith("." + bad)) return true;
        }
        return false;
    }

    private void toggleFindBar() {
        if (findBar == null) return;
        boolean show = findBar.getVisibility() != View.VISIBLE;
        findBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show && edtFind != null) edtFind.requestFocus();
    }

    private void startVoiceSearchInput() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
            i.putExtra(RecognizerIntent.EXTRA_PROMPT, "बोलें: वेबसाइट या DuckDuckGo सर्च...");
            startActivityForResult(i, REQ_VOICE_SEARCH);
        } catch (Exception e) {
            Toast.makeText(this, "Voice input unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VOICE_SEARCH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (list != null && !list.isEmpty()) {
                String q = list.get(0);
                if (edtUrl != null) edtUrl.setText(q);
                navigateCurrent(q);
            }
        }
    }

    private void buildReaderOverlay(FrameLayout root) {
        readerOverlay = new FrameLayout(this);
        readerOverlay.setBackgroundColor(Color.parseColor("#EE070C18"));
        readerOverlay.setVisibility(View.GONE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        txtReaderTitle = new TextView(this);
        txtReaderTitle.setText("📖 Reader Mode");
        txtReaderTitle.setTextColor(Color.parseColor("#38BDF8"));
        txtReaderTitle.setTextSize(15);
        txtReaderTitle.setTypeface(Typeface.DEFAULT_BOLD);
        txtReaderTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hdr.addView(txtReaderTitle);

        Button btnReadSpeak = iconChip("🔊 Listen", Color.parseColor("#0E7490"), Color.WHITE);
        btnReadSpeak.setPadding(dp(10), 0, dp(10), 0);
        btnReadSpeak.setOnClickListener(v -> speakAiText(txtReaderBody != null ? txtReaderBody.getText().toString() : ""));
        hdr.addView(btnReadSpeak, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));

        Button btnRx = iconChip("✕", Color.parseColor("#2B111C"), Color.parseColor("#FCA5A5"));
        btnRx.setOnClickListener(v -> readerOverlay.setVisibility(View.GONE));
        LinearLayout.LayoutParams rxLp = new LinearLayout.LayoutParams(dp(32), dp(32)); rxLp.leftMargin = dp(6);
        hdr.addView(btnRx, rxLp);
        box.addView(hdr);

        ScrollView sc = new ScrollView(this);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scLp.topMargin = dp(10);
        txtReaderBody = new TextView(this);
        txtReaderBody.setTextColor(Color.parseColor("#F1F5F9"));
        txtReaderBody.setTextSize(15.5f);
        txtReaderBody.setLineSpacing(dp(5), 1.15f);
        sc.addView(txtReaderBody);
        box.addView(sc, scLp);

        readerOverlay.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(readerOverlay);
    }

    private void openReaderMode() {
        BrowserTab t = getCurrentTab();
        if (t == null) return;
        readerOverlay.setVisibility(View.VISIBLE);
        if (txtReaderTitle != null) txtReaderTitle.setText("📖 " + (t.title != null ? t.title : "Reader Mode"));
        if (txtReaderBody != null) txtReaderBody.setText("⏳ साफ़ लेख लोड हो रहा है...");
        t.webView.evaluateJavascript(
                "(function(){try{var el=document.querySelector('article,main,[role=main]')||document.body;return JSON.stringify({title:document.title||'',text:(el?el.innerText:'').replace(/\\n{3,}/g,'\\n\\n').slice(0,12000)});}catch(e){return '{}';}})()",
                val -> {
                    try {
                        String raw = val;
                        if (raw != null && raw.startsWith("\"") && raw.endsWith("\"")) {
                            raw = new JSONObject("{\"v\":" + raw + "}").getString("v");
                        }
                        JSONObject j = new JSONObject(raw == null ? "{}" : raw);
                        String body = j.optString("text", "").trim();
                        if (txtReaderBody != null) txtReaderBody.setText(body.isEmpty() ? "इस पेज पर पढ़ने योग्य टेक्स्ट नहीं मिला।" : body);
                    } catch (Exception e) {
                        if (txtReaderBody != null) txtReaderBody.setText("Reader error: " + e.getMessage());
                    }
                });
    }

    private BrowserTab getCurrentTab() {
        return (activeTabIdx >= 0 && activeTabIdx < tabs.size()) ? tabs.get(activeTabIdx) : null;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && getCurrentFocus() != null) {
                imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
            }
        } catch (Exception ignored) {}
    }

    private Button iconChip(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(fg);
        b.setTextSize(12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(pillBg(bg, Color.parseColor("#29416B"), 10));
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setMinWidth(0); b.setMinimumWidth(0);
        return b;
    }

    private Button navDockBtn(String text, String bgHex, String fgHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor(fgHex));
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(pillBg(Color.parseColor(bgHex), Color.parseColor("#23375A"), 12));
        b.setPadding(dp(2), 0, dp(2), 0);
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setMinWidth(0); b.setMinimumWidth(0);
        return b;
    }

    private GradientDrawable pillBg(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(dp(1), stroke);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable gradientPill(int c1, int c2, int radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        if (readerOverlay != null && readerOverlay.getVisibility() == View.VISIBLE) {
            readerOverlay.setVisibility(View.GONE);
            return;
        }
        if (aiOverlay != null && aiOverlay.getVisibility() == View.VISIBLE) {
            aiOverlay.setVisibility(View.GONE);
            return;
        }
        if (tabsOverlay != null && tabsOverlay.getVisibility() == View.VISIBLE) {
            tabsOverlay.setVisibility(View.GONE);
            return;
        }
        BrowserTab t = getCurrentTab();
        if (t != null && t.webView.canGoBack()) {
            t.webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        if (activeInstance == this) {
            activeInstance = null;
        }
        aiExecutor.shutdownNow();
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) {}
        }
        for (BrowserTab t : tabs) {
            try { t.webView.destroy(); } catch (Exception ignored) {}
        }
        tabs.clear();
        super.onDestroy();
    }
}
