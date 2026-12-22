package com.auto2d.studio;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/**
 * Quick Settings Tile ("Jarvis Bank Mode"):
 * Pull down Quick Settings anywhere to pause Floating HUD + Accessibility before opening
 * Paytm / PhonePe / Google Pay / Banking apps, or restore them afterward in 1 tap.
 */
public class JarvisBankTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        syncTileUi();
    }

    @Override
    public void onClick() {
        super.onClick();
        StudioPrefs prefs = new StudioPrefs(this);
        boolean currentlyActive = JarvisAccessibilityService.isSystemAccessibilityActive(this)
                || JarvisForegroundService.isOverlayShowing()
                || JarvisForegroundService.isScreenStreamActive();

        if (currentlyActive || !prefs.isBankSafePaused()) {
            Intent svc = new Intent(this, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_ENTER_BANK_SAFE_MODE);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
            Toast.makeText(this, "🏦 Bank Safe Mode ON — अब Paytm/GPay खोल सकते हैं", Toast.LENGTH_SHORT).show();
        } else {
            Intent svc = new Intent(this, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_EXIT_BANK_SAFE_MODE);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);

            if (!JarvisAccessibilityService.isSystemAccessibilityActive(this)) {
                try {
                    Intent acc = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    acc.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (Build.VERSION.SDK_INT >= 34) {
                        PendingIntent pi = PendingIntent.getActivity(this, 7, acc,
                                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                        startActivityAndCollapse(pi);
                    } else {
                        startActivityAndCollapse(acc);
                    }
                    Toast.makeText(this, "Installed Apps → Jarvis UI & Screen Control ऑन करें", Toast.LENGTH_LONG).show();
                } catch (Exception ignored) {}
            }
        }
        syncTileUi();
    }

    private void syncTileUi() {
        Tile tile = getQsTile();
        if (tile == null) return;
        StudioPrefs prefs = new StudioPrefs(this);
        boolean bankPaused = prefs.isBankSafePaused() && !JarvisAccessibilityService.isSystemAccessibilityActive(this);
        tile.setLabel(bankPaused ? "Bank Safe: ON" : "Jarvis Active");
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(bankPaused ? "Tap to restore" : "Tap for Paytm/UPI");
        }
        tile.setState(bankPaused ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
        tile.updateTile();
    }
}
