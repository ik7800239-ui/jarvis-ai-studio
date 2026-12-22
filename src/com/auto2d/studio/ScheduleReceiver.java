package com.auto2d.studio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class ScheduleReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        StudioPrefs prefs = new StudioPrefs(context);
        String action = intent != null ? intent.getAction() : "";
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            DailyScheduler.applySchedule(context, prefs);
            if (prefs.isJarvisEnabled() && prefs.isBootAutoStart()) {
                try {
                    Intent jSvc = new Intent(context, JarvisForegroundService.class);
                    jSvc.setAction(JarvisForegroundService.ACTION_POWER_ON_JARVIS);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(jSvc);
                    } else {
                        context.startService(jSvc);
                    }
                } catch (Exception e) {
                    prefs.addLog("Boot auto-start blocked by OS: " + e.getMessage());
                }
            }
            return;
        }
        if ("com.example.jarvis.ACTION_DAILY_RUN".equals(action)) {
            try {
                Intent svc = new Intent(context, AutoPilotService.class);
                svc.putExtra("auto_upload", true);
                svc.putExtra("from_alarm", true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svc);
                } else {
                    context.startService(svc);
                }
            } catch (Exception e) {
                prefs.addLog("Alarm FGS blocked, dispatching JobScheduler: " + e.getMessage());
                try {
                    android.app.job.JobScheduler js = (android.app.job.JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
                    if (js != null) {
                        android.os.PersistableBundle ex = new android.os.PersistableBundle();
                        ex.putBoolean("immediate", true);
                        js.schedule(new android.app.job.JobInfo.Builder(
                                DailyUploadJobService.JOB_ID + 1,
                                new android.content.ComponentName(context, DailyUploadJobService.class))
                                .setOverrideDeadline(15000L)
                                .setExtras(ex)
                                .build());
                    }
                } catch (Exception ignored) {}
            }
        }
    }
}
