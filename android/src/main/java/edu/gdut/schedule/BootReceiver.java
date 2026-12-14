package edu.gdut.schedule;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
            || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
            || Intent.ACTION_TIME_CHANGED.equals(action)
            || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
            || Intent.ACTION_DATE_CHANGED.equals(action)
            || AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action)) {
            PendingResult pending = goAsync();
            Context appContext = context.getApplicationContext();
            boolean dateOnly = Intent.ACTION_DATE_CHANGED.equals(action);
            new Thread(
                () -> {
                    try {
                        if (!dateOnly) {
                            FocusScheduler.restore(appContext);
                        } else {
                            FocusScheduler.scheduleNextMidnightWidgetRefresh(appContext);
                        }
                        WidgetDataStore.refreshAllWidgets(appContext);
                    } catch (Exception ignored) {
                    } finally {
                        pending.finish();
                    }
                },
                "focus-boot-restore"
            ).start();
        }
    }
}
