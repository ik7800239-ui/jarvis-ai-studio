package com.auto2d.studio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.telephony.TelephonyManager;

/**
 * Listens for Android carrier call states (RINGING, OFFHOOK, IDLE) so Jarvis can
 * announce incoming callers on the HUD, switch speakerphone without breaking MODE_IN_CALL,
 * and assist live during speakerphone calls.
 */
public class PhoneCallReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
            return;
        }
        try {
            if (!new StudioPrefs(context).isJarvisEnabled()) {
                return;
            }
            String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
            if (state == null) return;
            String number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);

            Intent svc = new Intent(context, JarvisForegroundService.class);
            svc.setAction(JarvisForegroundService.ACTION_PHONE_STATE_EVENT);
            svc.putExtra("call_state", state);
            if (number != null) svc.putExtra("incoming_number", number);
            if (Build.VERSION.SDK_INT >= 26) {
                try {
                    context.startForegroundService(svc);
                } catch (Throwable bgErr) {
                    try { context.startService(svc); } catch (Throwable ignored) {}
                }
            } else {
                context.startService(svc);
            }
        } catch (Throwable ignored) {}
    }
}
