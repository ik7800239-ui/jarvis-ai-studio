package com.auto2d.studio;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Intent;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * OS-persisted JobScheduler safeguard so Auto3D Studio Daily Auto-Upload runs reliably
 * every single day even after reboots or OEM background alarm throttling.
 */
public class DailyUploadJobService extends JobService {

    public static final int JOB_ID = 4041;

    @Override
    public boolean onStartJob(JobParameters params) {
        try {
            StudioPrefs prefs = new StudioPrefs(this);
            boolean immediate = params != null && params.getExtras() != null
                    && params.getExtras().getBoolean("immediate", false);

            if (immediate || shouldRunDailyUploadNow(prefs)) {
                Intent svc = new Intent(this, AutoPilotService.class);
                svc.putExtra("auto_upload", true);
                svc.putExtra("from_alarm", true);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
                else startService(svc);
            }
        } catch (Exception e) {
            try {
                new StudioPrefs(this).addLog("Daily Job catch-up note: " + e.getMessage());
            } catch (Exception ignored) {}
        }
        jobFinished(params, false);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }

    public static boolean shouldRunDailyUploadNow(StudioPrefs prefs) {
        if (prefs == null) return false;
        long now = System.currentTimeMillis();
        long queuedAt = CampaignQueue.peekSoonestPendingMs(prefs, now);
        if (queuedAt > 0 && queuedAt <= now + 60_000L) {
            return true;
        }
        if (!prefs.isScheduleEnabled()) return false;
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(now));
        if (today.equals(prefs.getLastAutoUploadDate())) return false;

        Calendar cal = Calendar.getInstance();
        int curMins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        int targetMins = prefs.getScheduleHour() * 60 + prefs.getScheduleMinute();
        return curMins >= targetMins;
    }
}
