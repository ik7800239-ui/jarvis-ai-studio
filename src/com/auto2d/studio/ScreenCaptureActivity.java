package com.auto2d.studio;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Translucent one-shot activity that requests Android MediaProjection screen-stream consent
 * so JarvisGameAgent can inspect Free Fire MAX at ~20 FPS without the 1-second Accessibility throttle.
 */
public class ScreenCaptureActivity extends Activity {

    private static final int REQ_MEDIA_PROJECTION = 4041;
    private String pendingGame = "";
    private String pendingGoal = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pendingGame = getIntent() != null ? getIntent().getStringExtra("game") : "";
        pendingGoal = getIntent() != null ? getIntent().getStringExtra("goal") : "";
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                finish();
                return;
            }
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MEDIA_PROJECTION);
        } catch (Exception e) {
            Toast.makeText(this, "Screen Stream unavailable: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MEDIA_PROJECTION) {
            Intent svc = new Intent(this, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_MEDIA_PROJECTION_RESULT);
            svc.putExtra("result_code", resultCode);
            svc.putExtra("result_data", data);
            svc.putExtra("game", pendingGame == null ? "" : pendingGame);
            svc.putExtra("goal", pendingGoal == null ? "" : pendingGoal);
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
                else startService(svc);
            } catch (Exception ignored) {}
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
