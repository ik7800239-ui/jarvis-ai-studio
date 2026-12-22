package com.auto2d.studio;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

public class AssistActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Settings.canDrawOverlays(this)) {
            Intent svc = new Intent(this, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_ASSISTANT_TRIGGER);
            svc.putExtra("from_voice_session", false);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
            else startService(svc);
        } else {
            Intent main = new Intent(this, MainActivity.class);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            main.putExtra("trigger_voice", true);
            startActivity(main);
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
