package edu.gdut.schedule;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.app.PendingIntent;

import org.json.JSONObject;

public class CourseReminderReceiver extends BroadcastReceiver {
    static final String ACTION_SHOW = "edu.gdut.schedule.SHOW_FOCUS";
    static final String ACTION_UPDATE = "edu.gdut.schedule.UPDATE_FOCUS";
    static final String ACTION_CANCEL = "edu.gdut.schedule.CANCEL_FOCUS";
    static final String ACTION_REPLENISH = "edu.gdut.schedule.REPLENISH_FOCUS";
    static final String ACTION_WIDGET_MIDNIGHT_REFRESH = "edu.gdut.schedule.WIDGET_MIDNIGHT_REFRESH";
    static final String ACTION_WIDGET_SAFETY_REFRESH = "edu.gdut.schedule.WIDGET_SAFETY_REFRESH";
    static final String ACTION_TEST = "edu.gdut.schedule.TEST_FOCUS";
    static final String ACTION_TEST_CANCEL = "edu.gdut.schedule.TEST_CANCEL_FOCUS";
    static final String ACTION_DISMISS_ISLAND = "edu.gdut.schedule.DISMISS_ISLAND";
    static final String ACTION_COMPLETE_TASK = "edu.gdut.schedule.COMPLETE_TASK";
    static final String EXTRA_EVENT = "event";
    static final String EXTRA_UPDATE_REQUEST_CODE = "update_request_code";
    static final String EXTRA_NOTIFICATION_ID = "notification_id";
    static final String EXTRA_TASK_ID = "task_id";
    static final String EXTRA_EVENT_ID = "event_id";
    static final String EXTRA_EXPIRE_AT = "expire_at";
    static final String CHANNEL_ID = "course_focus";
    static final String CHANNEL_SILENT_ID = "course_focus_silent";
    static final int NOTIFICATION_ID = 4301;
    static final int TEST_COURSE_NOTIFICATION_ID = 4303;
    static final int TEST_EXAM_NOTIFICATION_ID = 4304;
    static final int TEST_COURSE_DAY_NOTIFICATION_ID = 4305;
    static final int PINNED_TASK_NOTIFICATION_ID = 4306;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        try {
            String action = intent.getAction();
            int notificationId =
                intent.getIntExtra(EXTRA_NOTIFICATION_ID, NOTIFICATION_ID);
            if (ACTION_CANCEL.equals(action) || ACTION_DISMISS_ISLAND.equals(action)) {
                FocusNotificationDispatcher.cancel(context, notificationId);
                if (ACTION_DISMISS_ISLAND.equals(action)) {
                    String eventId = intent.getStringExtra(EXTRA_EVENT_ID);
                    long expireAt = intent.getLongExtra(EXTRA_EXPIRE_AT, 0L);
                    if (eventId != null && !eventId.isEmpty()) {
                        PendingResult pending = goAsync();
                        Context appContext = context.getApplicationContext();
                        new Thread(() -> {
                            try {
                                FocusScheduler.markEventDismissed(appContext, eventId, expireAt);
                            } catch (Exception ignored) {
                            } finally {
                                pending.finish();
                            }
                        }, "focus-dismiss").start();
                    }
                }
                return;
            }
            if (ACTION_COMPLETE_TASK.equals(action)) {
                String taskId = intent.getStringExtra(EXTRA_TASK_ID);
                if (notificationId > 0) {
                    FocusNotificationDispatcher.cancel(context, notificationId);
                }
                if (taskId != null && !taskId.isEmpty()) {
                    PendingResult pending = goAsync();
                    Context appContext = context.getApplicationContext();
                    new Thread(() -> {
                        try {
                            WidgetDataStore.markTaskCompleted(appContext, taskId);
                            CalendarSyncHelper.deleteSyncedTaskEvent(appContext, taskId);
                            if (WidgetDataStore.clearPinnedTaskIfMatches(appContext, taskId)) {
                                FocusNotificationDispatcher.cancel(
                                    appContext,
                                    PINNED_TASK_NOTIFICATION_ID
                                );
                            }
                        } catch (Exception ignored) {
                        } finally {
                            pending.finish();
                        }
                    }, "task-complete-broadcast").start();
                }
                return;
            }
            if (ACTION_WIDGET_MIDNIGHT_REFRESH.equals(action)
                || ACTION_WIDGET_SAFETY_REFRESH.equals(action)) {
                PendingResult pending = goAsync();
                Context appContext = context.getApplicationContext();
                boolean forceRefresh = ACTION_WIDGET_MIDNIGHT_REFRESH.equals(action);
                new Thread(
                    () -> {
                        try {
                            if (forceRefresh || WidgetDataStore.needsPeriodicRefresh(appContext)) {
                                WidgetDataStore.refreshAllWidgets(appContext);
                            }
                            FocusScheduler.scheduleNextMidnightWidgetRefresh(appContext);
                        } catch (Exception ignored) {
                        } finally {
                            pending.finish();
                        }
                    },
                    "widget-midnight-refresh"
                ).start();
                return;
            }
            if (ACTION_REPLENISH.equals(action)) {
                PendingResult pending = goAsync();
                Context appContext = context.getApplicationContext();
                new Thread(
                    () -> {
                        try {
                            FocusScheduler.restore(appContext);
                        } catch (Exception ignored) {
                        } finally {
                            pending.finish();
                        }
                    },
                    "focus-replenish"
                ).start();
                return;
            }
            if (ACTION_TEST.equals(action)) {
                FocusNotificationDispatcher.showTest(context);
                return;
            }
            if (ACTION_TEST_CANCEL.equals(action)) {
                FocusNotificationDispatcher.cancel(
                    context,
                    TEST_COURSE_NOTIFICATION_ID
                );
                FocusNotificationDispatcher.cancel(
                    context,
                    TEST_EXAM_NOTIFICATION_ID
                );
                FocusNotificationDispatcher.cancel(
                    context,
                    TEST_COURSE_DAY_NOTIFICATION_ID
                );
                return;
            }
            if (ACTION_SHOW.equals(action)) {
                String raw = intent.getStringExtra(EXTRA_EVENT);
                if (raw != null) {
                    JSONObject event = new JSONObject(raw);
                    if (isExpired(event) || FocusScheduler.isEventDismissed(context, event.optString("id", ""))) {
                        FocusNotificationDispatcher.cancel(context, notificationId);
                    } else {
                        showEvent(context, event, notificationId);
                    }
                }
                if (WidgetDataStore.needsRefreshForToday(context)) {
                    PendingResult pending = goAsync();
                    Context appContext = context.getApplicationContext();
                    new Thread(
                        () -> {
                            try {
                                WidgetDataStore.refreshAllWidgets(appContext);
                                FocusScheduler.scheduleNextMidnightWidgetRefresh(appContext);
                            } catch (Exception ignored) {
                            } finally {
                                pending.finish();
                            }
                        },
                        "widget-piggyback-refresh"
                    ).start();
                }
                return;
            }
            if (ACTION_UPDATE.equals(action)) {
                String raw = intent.getStringExtra(EXTRA_EVENT);
                if (raw == null) return;
                JSONObject event = new JSONObject(raw);
                if (isExpired(event)) {
                    FocusNotificationDispatcher.cancel(context, notificationId);
                    return;
                }
                if (!isNotificationActive(context, notificationId)) {
                    return;
                }
                if ("course".equals(event.optString("kind", "course"))) {
                    FocusNotificationDispatcher.showCourse(
                        context,
                        event,
                        notificationId
                    );
                    FocusScheduler.scheduleNextUpdate(
                        context,
                        event,
                        intent.getIntExtra(EXTRA_UPDATE_REQUEST_CODE, 0)
                    );
                }
            }
        } catch (Exception ignored) {
            // A malformed alarm must never crash the app.
        }
    }

    private static boolean isNotificationActive(Context context, int notificationId) {
        NotificationManager manager =
            (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return false;
        try {
            for (android.service.notification.StatusBarNotification item : manager.getActiveNotifications()) {
                if (item.getId() == notificationId) return true;
            }
            return false;
        } catch (Exception ignored) {
            return true;
        }
    }

    private static boolean isExpired(JSONObject event) {
        long endAt = event.optLong("endAt", 0);
        long expireAt = event.optLong("expireAt", endAt);
        return expireAt > 0 && expireAt <= System.currentTimeMillis();
    }

    private static void showEvent(Context context, JSONObject event, int notificationId) {
        String kind = event.optString("kind", "course");
        if ("course".equals(kind)) {
            FocusNotificationDispatcher.showCourse(context, event, notificationId);
        } else {
            FocusNotificationDispatcher.showTimedNotice(
                context,
                event,
                notificationId
            );
        }
    }

    static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "课程与考试焦点提醒", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("上课前、考试及截止前 2 小时的单次提醒（绝不循环响铃）");
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);

        NotificationChannel silentChannel = new NotificationChannel(
            CHANNEL_SILENT_ID,
            "日程静默预警与盯办",
            NotificationManager.IMPORTANCE_DEFAULT
        );
        silentChannel.setDescription("7天/3天/1天/早间静默预警与手动上岛盯办，0响铃0震动");
        silentChannel.setSound(null, null);
        silentChannel.enableVibration(false);
        manager.createNotificationChannel(silentChannel);
    }

    static PendingIntent appIntent(Context context) {
        Intent launch = new Intent(context, MainActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(context, 0, launch, flags);
    }

    static Notification.Builder baseBuilder(Context context) {
        return baseBuilder(context, false);
    }

    static Notification.Builder baseBuilder(Context context, boolean silent) {
        ensureChannel(context);
        String channelId = silent ? CHANNEL_SILENT_ID : CHANNEL_ID;
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(context, channelId)
            : new Notification.Builder(context);
        builder.setSmallIcon(R.drawable.ic_notification)
            .setColor(Color.parseColor("#0B57D0"))
            .setContentIntent(appIntent(context))
            .setAutoCancel(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_EVENT);
        if (silent && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setSound(null).setVibrate(null);
        }
        return builder;
    }

    static void attachTaskActions(
        Notification.Builder builder,
        Context context,
        JSONObject event,
        int notificationId
    ) {
        if (builder == null || context == null || event == null) return;
        String taskId = event.optString("taskId", "");
        if (taskId.isEmpty()) return;

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;

        Intent completeIntent = new Intent(context, CourseReminderReceiver.class);
        completeIntent.setAction(ACTION_COMPLETE_TASK);
        completeIntent.putExtra(EXTRA_TASK_ID, taskId);
        completeIntent.putExtra(EXTRA_NOTIFICATION_ID, notificationId);
        PendingIntent completePi = PendingIntent.getBroadcast(
            context,
            ("done-" + taskId + "-" + notificationId).hashCode() & 0x7fffffff,
            completeIntent,
            flags
        );

        builder.addAction(0, "标记已完成", completePi);
        String kind = event.optString("kind", "");
        if ("task-milestone".equals(kind) || "task-day".equals(kind)) {
            Intent dismissIntent = new Intent(context, CourseReminderReceiver.class);
            dismissIntent.setAction(ACTION_DISMISS_ISLAND);
            dismissIntent.putExtra(EXTRA_NOTIFICATION_ID, notificationId);
            String eventId = event.optString("id", "");
            if (!eventId.isEmpty()) {
                dismissIntent.putExtra(EXTRA_EVENT_ID, eventId);
                dismissIntent.putExtra(
                    EXTRA_EXPIRE_AT,
                    event.optLong("expireAt", event.optLong("endAt", 0L))
                );
            }
            PendingIntent dismissPi = PendingIntent.getBroadcast(
                context,
                ("dismiss-" + notificationId).hashCode() & 0x7fffffff,
                dismissIntent,
                flags
            );
            builder.addAction(0, "已知晓", dismissPi);
        }
    }
}
