package com.auto2d.studio;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/**
 * Zero-Battery Gemini-Style Quick Settings Tile ("Ask Jarvis"):
 * Pull down Quick Settings over ANY app and tap once to pop up the floating Jarvis sheet,
 * listen for one command, answer, and shut down the mic completely (0% background drain).
 */
public class JarvisVoiceTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile t = getQsTile();
        if (t == null) return;
        t.setLabel("Ask Jarvis");
        t.setState(Tile.STATE_ACTIVE);
        if (Build.VERSION.SDK_INT >= 29) {
            t.setSubtitle("Floating Sheet (0% Drain)");
        }
        t.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        StudioPrefs prefs = new StudioPrefs(this);
        prefs.setJarvisEnabled(true);
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "फ्लोटिंग विंडो के लिए Overlay परमिशन चालू करें", Toast.LENGTH_SHORT).show();
        }
        Intent assist = new Intent(this, AssistActivity.class);
        assist.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(this, 19, assist,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(assist);
            }
        } catch (Exception e) {
            Intent svc = new Intent(this, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_ASSISTANT_TRIGGER);
            svc.putExtra("from_voice_session", false);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        }
    }
}
