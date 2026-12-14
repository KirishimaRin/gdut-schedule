package edu.gdut.schedule;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

public class WidgetRefreshJobService extends JobService {
    static final int JOB_ID = 31020;
    private static final long PERIOD_MS = 30L * 60L * 1000L;
    private volatile Thread workerThread;

    static void ensureScheduled(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        if (!WidgetDataStore.hasAnyActiveWidgets(app)) {
            cancel(app);
            return;
        }
        try {
            JobScheduler scheduler =
                (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;
            if (scheduler.getPendingJob(JOB_ID) != null) return;
            JobInfo info = new JobInfo.Builder(
                JOB_ID,
                new ComponentName(app, WidgetRefreshJobService.class)
            )
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .build();
            scheduler.schedule(info);
        } catch (Exception ignored) {}
    }

    static void cancel(Context context) {
        if (context == null) return;
        try {
            JobScheduler scheduler =
                (JobScheduler) context.getApplicationContext().getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler != null) scheduler.cancel(JOB_ID);
        } catch (Exception ignored) {}
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Context app = getApplicationContext();
        Thread t = new Thread(
            () -> {
                try {
                    if (WidgetDataStore.hasAnyActiveWidgets(app)) {
                        if (WidgetDataStore.needsPeriodicRefresh(app)) {
                            WidgetDataStore.refreshAllWidgets(app);
                        }
                        FocusScheduler.scheduleNextMidnightWidgetRefresh(app);
                    } else {
                        FocusScheduler.cancelWidgetRefreshAlarms(app);
                    }
                } catch (Exception ignored) {
                } finally {
                    jobFinished(params, false);
                }
            },
            "widget-periodic-refresh"
        );
        workerThread = t;
        t.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread t = workerThread;
        workerThread = null;
        if (t != null) t.interrupt();
        return false;
    }
}
