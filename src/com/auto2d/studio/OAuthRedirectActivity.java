package com.auto2d.studio;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

public class OAuthRedirectActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        handleUri(getIntent() != null ? getIntent().getData() : null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleUri(intent != null ? intent.getData() : null);
    }

    private void handleUri(Uri uri) {
        if (uri == null) {
            finish();
            return;
        }
        StudioPrefs prefs = new StudioPrefs(this);
        String uriStr = uri.toString();
        if (uriStr.contains("mcp_connected")) {
            String msg = uri.getQueryParameter("msg");
            boolean ok = "1".equals(uri.getQueryParameter("ok"));
            prefs.addLog("MCP Auth: " + (msg != null ? msg : (ok ? "Connected" : "Failed")));
            Toast.makeText(this, msg != null && !msg.isEmpty() ? msg : (ok ? "✅ Connected!" : "Auth failed"), Toast.LENGTH_LONG).show();
            OAuthManager.notifyAuthChanged(this);
            openMain();
            return;
        }

        String code = uri.getQueryParameter("code");
        String state = uri.getQueryParameter("state");
        String err = uri.getQueryParameter("error");

        if (err != null) {
            prefs.addLog("OAuth रद्द या त्रुटि: " + err);
            Toast.makeText(this, "OAuth त्रुटि: " + err, Toast.LENGTH_LONG).show();
            boolean backOs = prefs.isPendingJarvisOsRelayRecent();
            prefs.setPendingJarvisOsRelay(false);
            if (backOs && openJarvisOsCompanion()) {
                finish();
                return;
            }
            openMain();
            return;
        }

        if (code == null || code.isEmpty()) {
            openMain();
            return;
        }

        new Thread(() -> {
            final String msg;
            if (uriStr.contains("ig_callback")) {
                msg = OAuthManager.handleInstagramCode(this, prefs, code);
            } else if ("google_suite".equals(state) || "google_basic".equals(state)) {
                msg = OAuthManager.handleGoogleWorkspaceCode(this, prefs, code);
            } else {
                msg = OAuthManager.handleYouTubeCode(this, prefs, code);
            }
            final boolean returnToJarvisOs = msg.startsWith("OK:") && prefs.isPendingJarvisOsRelayRecent();
            if (returnToJarvisOs) {
                prefs.setPendingJarvisOsRelay(false);
            }
            runOnUiThread(() -> {
                String shown = msg.startsWith("OK:") ? ("कनेक्ट हो गया: " + msg.substring(3)) : msg;
                Toast.makeText(this, shown, Toast.LENGTH_LONG).show();
                if (returnToJarvisOs && openJarvisOsCompanion()) {
                    finish();
                    return;
                }
                openMain();
            });
        }).start();
    }

    private boolean openJarvisOsCompanion() {
        try {
            Intent i = new Intent("com.israil.jarvisos.ACTION_JARVIS_AI_OAUTH_SYNC");
            i.setClassName("com.israil.jarvisos", "com.israil.jarvisos.MainActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(i);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void openMain() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }
}
