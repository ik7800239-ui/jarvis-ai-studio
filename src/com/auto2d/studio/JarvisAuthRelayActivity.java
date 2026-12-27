package com.auto2d.studio;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Signature-verified relay Activity allowing companion JarvisOS (com.israil.jarvisos)
 * to initiate Google & YouTube Chrome PKCE OAuth using com.example.jarvis's registered
 * secret-less Android OAuth client and automatically return with synced tokens.
 */
public class JarvisAuthRelayActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!isAuthorizedCompanionCaller()) {
            Toast.makeText(this, "Unauthorized OAuth relay caller", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Intent intent = getIntent();
        String mode = intent != null ? intent.getStringExtra("scope_mode") : "workspace";
        StudioPrefs prefs = new StudioPrefs(this);
        prefs.setPendingJarvisOsRelay(true);
        boolean launched = "yt_only".equals(mode)
            ? OAuthManager.launchYouTubeOAuth(this, prefs)
            : ("basic".equals(mode)
                ? OAuthManager.launchGoogleBasicOAuth(this, prefs)
                : OAuthManager.launchGoogleWorkspaceOAuth(this, prefs));
        if (!launched) {
            prefs.setPendingJarvisOsRelay(false);
            Toast.makeText(this, "Could not open Chrome Google Sign-In.", Toast.LENGTH_SHORT).show();
        }
        finish();
    }

    private boolean isAuthorizedCompanionCaller() {
        PackageManager pm = getPackageManager();
        String selfPkg = getPackageName();
        String caller = getCallingPackage();
        if (caller != null && !caller.isEmpty()) {
            return pm.checkSignatures(selfPkg, caller) == PackageManager.SIGNATURE_MATCH;
        }
        Uri ref = getReferrer();
        if (ref != null && "android-app".equals(ref.getScheme())) {
            String hostPkg = ref.getHost();
            if (hostPkg != null && !hostPkg.isEmpty()) {
                return pm.checkSignatures(selfPkg, hostPkg) == PackageManager.SIGNATURE_MATCH;
            }
        }
        return false;
    }
}
