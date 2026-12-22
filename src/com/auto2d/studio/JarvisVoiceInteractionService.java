package com.auto2d.studio;

import android.content.Intent;
import android.os.Build;
import android.service.voice.VoiceInteractionService;

public class JarvisVoiceInteractionService extends VoiceInteractionService {
    @Override
    public void onReady() {
        super.onReady();
        if (!new StudioPrefs(this).isJarvisEnabled()) {
            return;
        }
        Intent svc = new Intent(this, JarvisForegroundService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
    }
}
