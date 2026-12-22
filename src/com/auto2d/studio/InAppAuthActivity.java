package com.auto2d.studio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * In-App Sign-In & OAuth Sheet inside J.A.R.V.I.S. UI:
 * Keeps OAuth consent, token generation, and MCP authentication inside Jarvis's own window
 * instead of jumping out to an external browser, and auto-completes on callback redirect.
 */
public class InAppAuthActivity extends Activity {

    public static final String EXTRA_URL = "auth_url";
    public static final String EXTRA_TITLE = "auth_title";

    private WebView webView;
    private ProgressBar progressBar;
    private TextView txtDomain;
    private String initialUrl = "";
    private volatile boolean completed = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initialUrl = getIntent() != null ? getIntent().getStringExtra(EXTRA_URL) : "";
        String title = getIntent() != null ? getIntent().getStringExtra(EXTRA_TITLE) : "Sign In";
        if (initialUrl == null || initialUrl.trim().isEmpty()) {
            finish();
            return;
        }
        initialUrl = initialUrl.trim();
        if (title == null || title.trim().isEmpty()) title = "Jarvis Secure Sign-In";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#080C16"));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(10), dp(12), dp(10));
        topBar.setBackgroundColor(Color.parseColor("#0F172A"));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText("🔒 " + title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(14);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setSingleLine(true);
        titleCol.addView(tvTitle);

        txtDomain = new TextView(this);
        txtDomain.setText(extractHost(initialUrl));
        txtDomain.setTextColor(Color.parseColor("#38BDF8"));
        txtDomain.setTextSize(11);
        txtDomain.setSingleLine(true);
        titleCol.addView(txtDomain);
        topBar.addView(titleCol);

        Button btnExt = new Button(this);
        btnExt.setText("🌐");
        btnExt.setTextSize(12);
        btnExt.setTextColor(Color.parseColor("#CBD5E1"));
        btnExt.setBackgroundColor(Color.parseColor("#1E293B"));
        LinearLayout.LayoutParams extLp = new LinearLayout.LayoutParams(dp(40), dp(34));
        extLp.rightMargin = dp(6);
        btnExt.setLayoutParams(extLp);
        btnExt.setOnClickListener(v -> {
            String cur = webView != null && webView.getUrl() != null ? webView.getUrl() : initialUrl;
            launchCustomTabFallback(cur);
        });
        topBar.addView(btnExt);

        Button btnClose = new Button(this);
        btnClose.setText("✕ Close");
        btnClose.setTextSize(12);
        btnClose.setTextColor(Color.WHITE);
        btnClose.setBackgroundColor(Color.parseColor("#334155"));
        btnClose.setPadding(dp(10), 0, dp(10), 0);
        btnClose.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));
        btnClose.setOnClickListener(v -> finish());
        topBar.addView(btnClose);

        root.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        root.addView(progressBar);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);
        ws.setSupportMultipleWindows(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progressBar != null) {
                    progressBar.setProgress(newProgress);
                    progressBar.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleInterceptUrl(request.getUrl() != null ? request.getUrl().toString() : "");
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleInterceptUrl(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (txtDomain != null && url != null) txtDomain.setText(extractHost(url));
                if (url != null && url.contains("disallowed_useragent")) {
                    launchCustomTabFallback(initialUrl);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
                if (!completed && url != null && (url.contains("/oauth/mcp-callback") && !url.contains("error="))) {
                    completed = true;
                    OAuthManager.notifyAuthChanged(InAppAuthActivity.this);
                    Toast.makeText(InAppAuthActivity.this, "✅ Connect ho gaya! Jarvis me wapas jaa rahe hain...", Toast.LENGTH_SHORT).show();
                    view.postDelayed(InAppAuthActivity.this::finish, 650);
                }
            }
        });

        root.addView(webView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        if (initialUrl.startsWith("https://accounts.google.com/")) {
            // Google Sign-In blocks embedded WebViews (disallowed_useragent), so open Chrome Custom Tab sheet
            launchCustomTabFallback(initialUrl);
        } else {
            webView.loadUrl(initialUrl);
        }
    }

    private boolean handleInterceptUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        if (url.startsWith("com.example.jarvis:") || url.startsWith("intent://mcp_connected") || url.startsWith("intent://oauth2redirect")) {
            completed = true;
            try { CookieManager.getInstance().flush(); } catch (Exception ignored) {}
            String normalized = url;
            if (normalized.startsWith("intent://")) {
                int hash = normalized.indexOf("#Intent;");
                String pathPart = hash > 0 ? normalized.substring("intent://".length(), hash) : normalized.substring("intent://".length());
                normalized = "com.example.jarvis://" + pathPart;
            }
            Intent cb = new Intent(this, OAuthRedirectActivity.class);
            cb.setData(Uri.parse(normalized));
            startActivity(cb);
            finish();
            return true;
        }
        if (url.startsWith("https://accounts.google.com/") || url.contains("disallowed_useragent")) {
            launchCustomTabFallback(url);
            return true;
        }
        return false;
    }

    private void launchCustomTabFallback(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            Bundle extras = new Bundle();
            if (Build.VERSION.SDK_INT >= 18) {
                extras.putBinder("android.support.customtabs.extra.SESSION", null);
            }
            extras.putInt("android.support.customtabs.extra.TOOLBAR_COLOR", Color.parseColor("#0F172A"));
            i.putExtras(extras);
            startActivity(i);
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Browser launch error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String extractHost(String u) {
        try {
            String h = Uri.parse(u).getHost();
            return (h != null && !h.isEmpty()) ? h : "jarvis-auth";
        } catch (Exception e) {
            return "jarvis-auth";
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            try { webView.destroy(); } catch (Exception ignored) {}
        }
        OAuthManager.notifyAuthChanged(this);
        super.onDestroy();
    }
}
