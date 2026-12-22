package com.auto2d.studio;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import java.util.Calendar;

public class DailyScheduler {

    public static void applySchedule(Context ctx, StudioPrefs prefs) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        PendingIntent pi = pendingIntent(ctx);
        am.cancel(pi);

        long now = System.currentTimeMillis();
        long triggerAt = Long.MAX_VALUE;

        if (prefs.isScheduleEnabled()) {
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, prefs.getScheduleHour());
            cal.set(Calendar.MINUTE, prefs.getScheduleMinute());
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            if (cal.getTimeInMillis() <= now + 5000L) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
            triggerAt = cal.getTimeInMillis();
        }

        long queuedAt = CampaignQueue.peekSoonestPendingMs(prefs, now);
        if (queuedAt > 0 && queuedAt < triggerAt) {
            triggerAt = queuedAt;
        }

        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (triggerAt == Long.MAX_VALUE) {
            if (js != null) js.cancel(DailyUploadJobService.JOB_ID);
            prefs.addLog("ऑटो-अपलोड शेड्यूल और क्यू दोनों बंद/खाली हैं।");
            return;
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                PendingIntent showIntent = PendingIntent.getActivity(
                        ctx, 405, new Intent(ctx, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(triggerAt, showIntent), pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        } catch (SecurityException se) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        }

        // Persisted OS JobScheduler safeguard across reboots & OEM battery throttling
        if (js != null) {
            try {
                long delayMs = Math.max(5000L, triggerAt - now);
                JobInfo ji = new JobInfo.Builder(
                        DailyUploadJobService.JOB_ID,
                        new ComponentName(ctx, DailyUploadJobService.class))
                        .setMinimumLatency(delayMs)
                        .setOverrideDeadline(delayMs + 15 * 60_000L)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .build();
                js.schedule(ji);
            } catch (Exception ignored) {}
        }

        String nextStr = new java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.getDefault())
            .format(new java.util.Date(triggerAt));
        prefs.addLog("अगला ऑटो-रन अलार्म + Job सेट: " + nextStr);
    }

    private static PendingIntent pendingIntent(Context ctx) {
        Intent i = new Intent(ctx, ScheduleReceiver.class);
        i.setAction("com.example.jarvis.ACTION_DAILY_RUN");
        return PendingIntent.getBroadcast(
            ctx, 404, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }
}
