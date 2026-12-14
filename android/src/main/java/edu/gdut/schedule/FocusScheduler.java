package edu.gdut.schedule;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class FocusScheduler {
    private static final String PREFS = "focus_schedule";
    private static final String EVENTS = "events";
    private static final String NOTIFICATION_IDS = "notification_ids";
    private static final String SCHEDULE_VERSION = "schedule_version";
    private static final String REQUEST_SLOTS = "request_slots";
    private static final String LAST_RESTORE_AT = "last_restore_at";
    private static final String DISMISSED_EVENTS = "dismissed_events";
    private static final int CURRENT_SCHEDULE_VERSION = 3;
    private static final int REQUEST_BASE = 5300;
    private static final int REQUEST_STRIDE = 3;
    private static final int MAX_EVENTS = 900;
    private static final int MAX_SCHEDULED_EVENTS = 120;
    private static final int REQUEST_REPLENISH = 31010;
    private static final int REQUEST_WIDGET_MIDNIGHT = 31011;
    private static final int REQUEST_WIDGET_MORNING = 31012;
    private static final int REQUEST_WIDGET_PRECLASS = 31013;
    private static final long MIN_REPLENISH_DELAY_MS = 6L * 60L * 60L * 1000L;
    private static final long MAX_REPLENISH_DELAY_MS = 3L * 24L * 60L * 60L * 1000L;
    private static final long REPLENISH_MARGIN_MS = 12L * 60L * 60L * 1000L;
    private static final long LEAD_MS = 30L * 60L * 1000L;
    private static final long UPDATE_INTERVAL_MS = 60L * 1000L;
    private static final long LATEST_EVENT_MS = 200L * 24L * 60L * 60L * 1000L;

    private FocusScheduler() {}

    static synchronized void replaceEvents(Context context, String rawEvents) {
        SharedPreferences preferences =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int previousSlots = Math.max(
            preferences.getInt(REQUEST_SLOTS, 0),
            savedEventCount(preferences.getString(EVENTS, "[]"))
        );
        List<JSONObject> events = parseAndFilter(rawEvents);
        Set<Integer> usedIds = new HashSet<>();
        for (int index = 0; index < events.size(); index += 1) {
            assignNotificationId(events.get(index), index, usedIds);
        }
        SharedPreferences.Editor editor = preferences.edit();
        JSONArray saved = new JSONArray();
        JSONArray notificationIds = new JSONArray();
        for (JSONObject event : events) saved.put(event);
        for (JSONObject event : events) {
            int id = event.optInt("notificationId", 0);
            if (id > 0) notificationIds.put(id);
        }
        Set<Integer> nextIds = notificationIdSet(notificationIds);
        cancelStaleNotifications(context, nextIds);
        editor.putString(EVENTS, saved.toString())
            .putString(NOTIFICATION_IDS, notificationIds.toString())
            .apply();
        scheduleAll(context, events, previousSlots);
        scheduleNextMidnightWidgetRefresh(context);
    }

    static synchronized void restore(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int previousSlots = Math.max(
            preferences.getInt(REQUEST_SLOTS, 0),
            savedEventCount(preferences.getString(EVENTS, "[]"))
        );
        List<JSONObject> events = parseAndFilter(preferences.getString(EVENTS, "[]"));
        Set<Integer> usedIds = new HashSet<>();
        for (int index = 0; index < events.size(); index += 1) {
            assignNotificationId(events.get(index), index, usedIds);
        }
        SharedPreferences.Editor editor = preferences.edit();
        JSONArray saved = new JSONArray();
        JSONArray notificationIds = new JSONArray();
        for (JSONObject event : events) saved.put(event);
        for (JSONObject event : events) {
            int id = event.optInt("notificationId", 0);
            if (id > 0) notificationIds.put(id);
        }
        Set<Integer> nextIds = notificationIdSet(notificationIds);
        cancelStaleNotifications(context, nextIds);
        editor.putString(EVENTS, saved.toString())
            .putString(NOTIFICATION_IDS, notificationIds.toString())
            .apply();
        scheduleAll(context, events, previousSlots);
        scheduleNextMidnightWidgetRefresh(context);
    }

    static synchronized void restoreIfDue(Context context, long minimumIntervalMs) {
        SharedPreferences preferences =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long lastRestoreAt = preferences.getLong(LAST_RESTORE_AT, 0);
        if (lastRestoreAt > 0 && now >= lastRestoreAt && now - lastRestoreAt < minimumIntervalMs) {
            return;
        }
        restore(context);
    }

    static synchronized void markEventDismissed(Context context, String eventId, long expireAt) {
        if (context == null || eventId == null || eventId.isEmpty()) return;
        SharedPreferences preferences =
            context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long keepUntil = expireAt > now ? expireAt : now + 24L * 60L * 60L * 1000L;
        JSONObject dismissed = loadDismissedMap(preferences, now);
        try {
            dismissed.put(eventId, keepUntil);
            preferences.edit().putString(DISMISSED_EVENTS, dismissed.toString()).apply();
        } catch (Exception ignored) {}
    }

    static synchronized boolean isEventDismissed(Context context, String eventId) {
        if (context == null || eventId == null || eventId.isEmpty()) return false;
        SharedPreferences preferences =
            context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        JSONObject dismissed = loadDismissedMap(preferences, now);
        return dismissed.optLong(eventId, 0L) > now;
    }

    private static JSONObject loadDismissedMap(SharedPreferences preferences, long now) {
        JSONObject cleaned = new JSONObject();
        try {
            JSONObject stored = new JSONObject(preferences.getString(DISMISSED_EVENTS, "{}"));
            java.util.Iterator<String> keys = stored.keys();
            boolean changed = false;
            while (keys.hasNext()) {
                String key = keys.next();
                long until = stored.optLong(key, 0L);
                if (until > now) {
                    cleaned.put(key, until);
                } else {
                    changed = true;
                }
            }
            if (changed) {
                preferences.edit().putString(DISMISSED_EVENTS, cleaned.toString()).apply();
            }
        } catch (Exception ignored) {}
        return cleaned;
    }

    static String status(Context context, String requestId) {
        try {
            CourseReminderReceiver.ensureChannel(context);
            String vendorMode = FocusNotificationDispatcher.vendorMode();
            String focusTemplate = FocusNotificationDispatcher.focusTemplate();
            boolean xiaomi = "xiaomi".equals(vendorMode);
            boolean vivo = "originos".equals(vendorMode);
            int protocol = xiaomi ? readFocusProtocol(context) : 0;
            Boolean islandFeature = xiaomi ? readIslandFeature() : null;
            FocusAccess focusAccess = xiaomi
                ? readFocusAccess(context)
                : FocusAccess.notQueried();
            Boolean promotedAllowed =
                FocusNotificationDispatcher.canPostPromoted(context);

            NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            boolean notifications = manager != null && manager.areNotificationsEnabled();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifications =
                    notifications
                        && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            == android.content.pm.PackageManager.PERMISSION_GRANTED;
            }
            NotificationChannel channel =
                manager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    ? null
                    : manager.getNotificationChannel(CourseReminderReceiver.CHANNEL_ID);
            boolean channelEnabled =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || (channel != null
                        && channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
            boolean islandCapable = xiaomi
                ? Boolean.TRUE.equals(islandFeature) && protocol >= 3
                : (vivo || Build.VERSION.SDK_INT >= 36);
            AlarmManager alarms =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            boolean exactAlarmAllowed =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                    || (alarms != null && alarms.canScheduleExactAlarms());
            boolean batteryUnrestricted = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PowerManager power =
                    (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                batteryUnrestricted =
                    power != null
                        && power.isIgnoringBatteryOptimizations(context.getPackageName());
            }
            boolean ready;
            if (xiaomi) {
                ready =
                    islandCapable
                        && focusAccess.querySucceeded
                        && focusAccess.allowed
                        && notifications
                        && channelEnabled;
            } else if (vivo && Build.VERSION.SDK_INT < 36) {
                ready = notifications && channelEnabled;
            } else if (Build.VERSION.SDK_INT >= 36) {
                ready =
                    notifications
                        && channelEnabled
                        && Boolean.TRUE.equals(promotedAllowed);
            } else {
                ready = notifications && channelEnabled;
            }
            String conclusion =
                focusConclusion(
                    vendorMode,
                    islandFeature,
                    protocol,
                    focusAccess,
                    notifications,
                    channelEnabled,
                    promotedAllowed
                );

            JSONObject next = null;
            long now = System.currentTimeMillis();
            for (JSONObject event : loadEvents(context)) {
                long startAt = event.optLong("startAt", 0);
                long expireAt = event.optLong("expireAt", event.optLong("endAt", 0));
                if (expireAt >= now) {
                    next = event;
                    break;
                }
            }
            return new JSONObject()
                .put("requestId", requestId)
                .put("ready", ready)
                .put("supported", islandCapable)
                .put("vendorMode", vendorMode)
                .put("brandFamily", FocusNotificationDispatcher.brandFamily())
                .put("conclusion", conclusion)
                .put(
                    "conclusionLabel",
                    focusConclusionLabel(conclusion, vendorMode)
                )
                .put("manufacturer", Build.MANUFACTURER)
                .put("brand", Build.BRAND)
                .put("model", Build.MODEL)
                .put("androidRelease", Build.VERSION.RELEASE)
                .put("sdkInt", Build.VERSION.SDK_INT)
                .put("appVersion", appVersion(context))
                .put("protocol", protocol)
                .put("focusDiagnosticsAvailable", xiaomi)
                .put(
                    "islandFeature",
                    islandFeature == null ? JSONObject.NULL : islandFeature
                )
                .put("islandQuerySucceeded", islandFeature != null)
                .put("permission", focusAccess.allowed)
                .put("focusQuerySucceeded", focusAccess.querySucceeded)
                .put("focusQueryState", focusAccess.state)
                .put("focusQueryError", focusAccess.error)
                .put("customFocusQuerySucceeded", focusAccess.customQuerySucceeded)
                .put(
                    "customFocusAllowed",
                    focusAccess.customQuerySucceeded
                        ? focusAccess.customAllowed
                        : JSONObject.NULL
                )
                .put("customFocusQueryState", focusAccess.customState)
                .put("customFocusQueryError", focusAccess.customError)
                .put(
                    "promotedNotificationsAllowed",
                    promotedAllowed == null
                        ? JSONObject.NULL
                        : promotedAllowed
                )
                .put("focusTemplate", focusTemplate)
                .put("notifications", notifications)
                .put("channelEnabled", channelEnabled)
                .put("channel", "课程与考试焦点提醒")
                .put("exactAlarmAllowed", exactAlarmAllowed)
                .put("batteryUnrestricted", batteryUnrestricted)
                .put("nextEvent", next == null ? JSONObject.NULL : displayEvent(next))
                .put("notice", noticeFor(conclusion, vendorMode))
                .toString();
        } catch (Exception ignored) {
            return "{\"requestId\":" + JSONObject.quote(requestId) + ",\"supported\":false,\"notice\":\"无法读取系统焦点通知状态\"}";
        }
    }

    static boolean showTest(Context context) {
        CourseReminderReceiver.ensureChannel(context);
        return FocusNotificationDispatcher.showTest(context);
    }

    static boolean showExamTest(Context context) {
        CourseReminderReceiver.ensureChannel(context);
        return FocusNotificationDispatcher.showExamTest(context);
    }

    static boolean showCourseDayTest(Context context) {
        CourseReminderReceiver.ensureChannel(context);
        return FocusNotificationDispatcher.showCourseDayTest(context);
    }

    static void cancelTest(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) {
            cancelExisting(alarms, context, CourseReminderReceiver.ACTION_TEST, 31000);
            cancelExisting(alarms, context, CourseReminderReceiver.ACTION_TEST_CANCEL, 31001);
        }
        FocusNotificationDispatcher.cancel(
            context,
            CourseReminderReceiver.TEST_COURSE_NOTIFICATION_ID
        );
        FocusNotificationDispatcher.cancel(
            context,
            CourseReminderReceiver.TEST_EXAM_NOTIFICATION_ID
        );
        FocusNotificationDispatcher.cancel(
            context,
            CourseReminderReceiver.TEST_COURSE_DAY_NOTIFICATION_ID
        );
    }

    static boolean isTestNotificationActive(Context context) {
        NotificationManager manager =
            (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return false;
        try {
            for (StatusBarNotification notification : manager.getActiveNotifications()) {
                int id = notification.getId();
                if (id == CourseReminderReceiver.TEST_COURSE_NOTIFICATION_ID
                    || id == CourseReminderReceiver.TEST_EXAM_NOTIFICATION_ID
                    || id == CourseReminderReceiver.TEST_COURSE_DAY_NOTIFICATION_ID) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    static boolean showTestDelayed(Context context) {
        CourseReminderReceiver.ensureChannel(context);
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(CourseReminderReceiver.ACTION_TEST);
        PendingIntent pending = pendingBroadcast(context, intent, 31000);
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return false;
        long showAt = System.currentTimeMillis() + 10_000L;
        setExact(alarms, showAt, pending);
        scheduleTestCleanup(context, showAt + 60_000L);
        return true;
    }

    static void scheduleTestCleanup(Context context, long endAt) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(CourseReminderReceiver.ACTION_TEST_CANCEL);
        PendingIntent pending = pendingBroadcast(context, intent, 31001);
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        setExact(alarms, endAt, pending);
    }

    static boolean openSettings(Context context) {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception ignored) {}

        Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        fallback.setData(Uri.parse("package:" + context.getPackageName()));
        fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(fallback);
            return true;
        } catch (Exception ignoredAgain) {
            return false;
        }
    }

    static boolean openPromotedNotificationSettings(Context context) {
        if (Build.VERSION.SDK_INT >= 36) {
            Intent promoted = new Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS");
            promoted.putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
            promoted.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tryStartActivity(context, promoted)) return true;

            Intent promotedWithUri = new Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS");
            promotedWithUri.setData(Uri.parse("package:" + context.getPackageName()));
            promotedWithUri.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tryStartActivity(context, promotedWithUri)) return true;
        }
        return openSettings(context);
    }

    static boolean openBackgroundSettings(Context context) {
        if (FocusNotificationDispatcher.isXiaomi()) {
            if (tryStartComponent(
                    context,
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )) {
                return true;
            }
            Intent vendorAction = new Intent("miui.intent.action.OP_AUTO_START");
            vendorAction.addCategory(Intent.CATEGORY_DEFAULT);
            vendorAction.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tryStartActivity(context, vendorAction)) return true;
        } else if (FocusNotificationDispatcher.isOppoFamily()) {
            String[][] oppoTargets = {
                {
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                },
                {
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.startupapp.StartupAppListActivity",
                },
                {
                    "com.oplus.battery",
                    "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity",
                },
                {
                    "com.oppo.safe",
                    "com.oppo.safe.permission.startup.StartupAppListActivity",
                },
            };
            for (String[] target : oppoTargets) {
                if (tryStartComponent(context, target[0], target[1])) return true;
            }
        } else if (FocusNotificationDispatcher.isVivo()) {
            String[][] vivoTargets = {
                {
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                },
                {
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
                },
                {
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
                },
            };
            for (String[] target : vivoTargets) {
                if (tryStartComponent(context, target[0], target[1])) return true;
            }
        } else if (FocusNotificationDispatcher.isHonor() || FocusNotificationDispatcher.isHuawei()) {
            String[][] huaweiTargets = {
                {
                    "com.hihonor.systemmanager",
                    "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                },
                {
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                },
                {
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.process.ProtectActivity",
                },
            };
            for (String[] target : huaweiTargets) {
                if (tryStartComponent(context, target[0], target[1])) return true;
            }
        } else {
            if (tryStartComponent(
                    context,
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )) {
                return true;
            }
        }

        return openApplicationDetails(context);
    }

    static boolean openExactAlarmSettings(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            intent.setData(Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (tryStartActivity(context, intent)) return true;
        }
        return openApplicationDetails(context);
    }

    static boolean openBatterySettings(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager power =
                (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            boolean unrestricted =
                power != null
                    && power.isIgnoringBatteryOptimizations(context.getPackageName());
            if (!unrestricted) {
                Intent direct = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                direct.setData(Uri.parse("package:" + context.getPackageName()));
                direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (tryStartActivity(context, direct)) return true;
            }
        }
        Intent intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (tryStartActivity(context, intent)) return true;
        return openApplicationDetails(context);
    }

    private static boolean tryStartComponent(Context context, String pkg, String cls) {
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(pkg, cls));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return tryStartActivity(context, intent);
    }

    private static boolean tryStartActivity(Context context, Intent intent) {
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean openApplicationDetails(Context context) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + context.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String appVersion(Context context) {
        try {
            PackageInfo info =
                context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            long code =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode()
                    : info.versionCode;
            return info.versionName + " (" + code + ")";
        } catch (Exception ignored) {
            return "未知版本";
        }
    }

    private static JSONObject displayEvent(JSONObject event) {
        try {
            String content = event.optString(
                "chipRight",
                event.optString("content", "")
            );
            return new JSONObject()
                .put("startAt", event.optLong("startAt", 0))
                .put("notifyAt", event.optLong("notifyAt", 0))
                .put("kind", event.optString("kind", "course"))
                .put("title", event.optString("title", "提醒"))
                .put("content", content);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private static int readFocusProtocol(Context context) {
        try {
            return Settings.System.getInt(
                context.getContentResolver(),
                "notification_focus_protocol",
                0
            );
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static Boolean readIslandFeature() {
        try {
            Class<?> clazz = Class.forName("android.os.SystemProperties");
            Object value =
                clazz.getDeclaredMethod("getBoolean", String.class, boolean.class)
                    .invoke(null, "persist.sys.feature.island", false);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static FocusAccess readFocusAccess(Context context) {
        FocusAccess standard = queryFocusAccess(context, "canShowFocus", "canShowFocus");
        FocusAccess custom = queryFocusAccess(context, "canCustomFocus", "canCustomFocus");
        return new FocusAccess(standard, custom);
    }

    private static FocusAccess queryFocusAccess(
        Context context,
        String method,
        String resultKey
    ) {
        try {
            Bundle extras = new Bundle();
            extras.putString("package", context.getPackageName());
            Bundle result =
                context.getContentResolver().call(
                    Uri.parse("content://miui.statusbar.notification.public"),
                    method,
                    null,
                    extras
                );
            if (result == null || !result.containsKey(resultKey)) {
                return new FocusAccess(false, false, "missing-result", "");
            }
            boolean allowed = result.getBoolean(resultKey, false);
            return new FocusAccess(
                true,
                allowed,
                allowed ? "allowed" : "disabled",
                ""
            );
        } catch (Exception error) {
            String name = error.getClass().getSimpleName();
            return new FocusAccess(false, false, "query-failed", name);
        }
    }

    private static String focusConclusion(
        String vendorMode,
        Boolean islandFeature,
        int protocol,
        FocusAccess focusAccess,
        boolean notifications,
        boolean channelEnabled,
        Boolean promotedAllowed
    ) {
        if (!notifications) return "notifications-disabled";
        if (!channelEnabled) return "channel-disabled";
        if ("xiaomi".equals(vendorMode)) {
            if (islandFeature == null) return "island-query-failed";
            if (!islandFeature) return "island-feature-missing";
            if (protocol < 3) return "focus-protocol-too-old";
            if (!focusAccess.querySucceeded) return "focus-query-failed";
            if (!focusAccess.allowed) return "focus-permission-disabled";
            return "ready";
        }
        if ("originos".equals(vendorMode) && Build.VERSION.SDK_INT < 36) return "ready";
        if (Build.VERSION.SDK_INT >= 36) {
            if (promotedAllowed == null) return "promoted-query-failed";
            if (!promotedAllowed) return "promoted-permission-disabled";
            return "ready";
        }
        return "standard-notification";
    }

    private static String focusConclusionLabel(
        String conclusion,
        String vendorMode
    ) {
        if ("ready".equals(conclusion)) {
            if ("xiaomi".equals(vendorMode)) return "小米超级岛条件已就绪";
            if ("originos".equals(vendorMode)) {
                return Build.VERSION.SDK_INT >= 36
                    ? "OriginOS 6 实时通知已就绪（由原子岛 SystemUI 决定是否显示）"
                    : "OriginOS 通知已就绪（原子通知由系统决定）";
            }
            return "原生 Live Updates 已就绪（由 SystemUI 决定是否显示）";
        }
        if ("notifications-disabled".equals(conclusion)) return "通知总开关未开启";
        if ("channel-disabled".equals(conclusion)) return "课程通知通道已关闭";
        if ("island-query-failed".equals(conclusion)) return "岛能力读取失败";
        if ("island-feature-missing".equals(conclusion)) return "本机未提供超级岛";
        if ("focus-protocol-too-old".equals(conclusion)) return "系统协议不支持";
        if ("focus-query-failed".equals(conclusion)) return "焦点权限读取失败";
        if ("focus-permission-disabled".equals(conclusion)) return "焦点权限/白名单未开放";
        if ("promoted-query-failed".equals(conclusion)) {
            return "实时通知权限读取失败";
        }
        if ("promoted-permission-disabled".equals(conclusion)) {
            return "实时通知权限未开放";
        }
        if ("standard-notification".equals(conclusion)) {
            return "普通通知可用";
        }
        return "状态未知";
    }

    private static String noticeFor(String conclusion, String vendorMode) {
        if ("notifications-disabled".equals(conclusion)) {
            return "应用通知总开关未开启。请点“打开系统通知设置”，允许“广工课表”发送通知。";
        }
        if ("channel-disabled".equals(conclusion)) {
            return "“课程与考试焦点提醒”通知通道被关闭。请在系统通知设置中重新允许此通道。";
        }
        if ("island-query-failed".equals(conclusion)) {
            return "无法读取 persist.sys.feature.island。当前设备可能不是支持超级岛的小米系统；课程仍会回退为普通通知。";
        }
        if ("island-feature-missing".equals(conclusion)) {
            return "系统未提供超级岛能力。课程仍会发送普通高优先级通知，但不会上岛。";
        }
        if ("focus-protocol-too-old".equals(conclusion)) {
            return "系统焦点通知协议低于 OS3，不支持超级岛。课程仍会发送普通通知。";
        }
        if ("focus-query-failed".equals(conclusion)) {
            return "无法读取小米焦点通知权限。可能是系统接口不可用或系统版本不匹配；普通通知仍会发送。";
        }
        if ("focus-permission-disabled".equals(conclusion)) {
            return "系统未向本应用开放焦点通知权限。请在系统通知设置里允许“广工课表”的焦点通知/实时通知；若设置中没有该开关，侧载应用会被系统白名单挡住，App 本身无法绕过。";
        }
        if ("promoted-query-failed".equals(conclusion)) {
            return "无法读取 Android 16 的实时通知权限。应用仍会发送普通通知，但可能不会显示原生胶囊。";
        }
        if ("promoted-permission-disabled".equals(conclusion)) {
            return "Android 16 未向本应用开放 promoted ongoing 通知。请允许通知和实时通知；最终权限仍由 SystemUI 控制。";
        }
        if ("standard-notification".equals(conclusion)) {
            return "当前系统低于 Android 16，也没有已适配的厂商通道。提醒会以普通高优先级通知发送。";
        }
        if ("originos".equals(vendorMode)) {
            if (Build.VERSION.SDK_INT >= 36) {
                return "OriginOS 6 使用 Android 16 公共实时通知接口并请求 promoted ongoing；是否显示原子岛胶囊由 OriginOS SystemUI 最终决定。";
            }
            return "已按 vivo 官方文档中的 notification.superx.* 字段发送普通通知，无需 root、Shizuku、Xposed 或额外插件；原子通知场景和 OriginOS SystemUI 仍决定是否上岛，不能保证一定显示。正式稳定上岛还需要符合 vivo 的场景/合作要求。";
        }
        if ("coloros".equals(vendorMode)) {
            return "ColorOS 使用 Android 16 公共实时通知接口并请求 promoted ongoing；是否显示胶囊由 ColorOS SystemUI 最终决定。";
        }
        if ("xiaomi".equals(vendorMode)) {
            return "系统条件已通过。课程、考试和每日自定义时间的次日课程安排均使用小米超级岛 param_v2 焦点通知。请用“立即测试”或考试/课程岛测试确认。";
        }
        return "Android 16 公共实时通知条件已就绪；是否显示原生胶囊由 SystemUI 最终决定。";
    }

    private static final class FocusAccess {
        final boolean querySucceeded;
        final boolean allowed;
        final String state;
        final String error;
        final boolean customQuerySucceeded;
        final boolean customAllowed;
        final String customState;
        final String customError;

        static FocusAccess notQueried() {
            return new FocusAccess(
                false,
                false,
                "not-queried",
                "",
                false,
                false,
                "not-queried",
                ""
            );
        }

        FocusAccess(boolean querySucceeded, boolean allowed, String state, String error) {
            this(querySucceeded, allowed, state, error, false, false, "not-queried", "");
        }

        FocusAccess(
            boolean querySucceeded,
            boolean allowed,
            String state,
            String error,
            boolean customQuerySucceeded,
            boolean customAllowed,
            String customState,
            String customError
        ) {
            this.querySucceeded = querySucceeded;
            this.allowed = allowed;
            this.state = state;
            this.error = error;
            this.customQuerySucceeded = customQuerySucceeded;
            this.customAllowed = customAllowed;
            this.customState = customState;
            this.customError = customError;
        }

        FocusAccess(FocusAccess standard, FocusAccess custom) {
            this(
                standard.querySucceeded,
                standard.allowed,
                standard.state,
                standard.error,
                custom.querySucceeded,
                custom.allowed,
                custom.state,
                custom.error
            );
        }
    }

    private static List<JSONObject> parseAndFilter(String raw) {
        List<JSONObject> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length(); i += 1) {
                JSONObject event = array.optJSONObject(i);
                if (event == null) continue;
                long startAt = event.optLong("startAt", 0);
                long endAt = event.optLong("endAt", 0);
                long expireAt = event.optLong("expireAt", endAt);
                // A zero-minute "课后收起" setting is valid: the notification
                // disappears exactly when the class starts.
                if (startAt <= 0 || endAt < startAt || expireAt <= now) continue;
                if (expireAt > now + LATEST_EVENT_MS) continue;
                result.add(event);
            }
        } catch (Exception ignored) {}
        Collections.sort(
            result,
            new Comparator<JSONObject>() {
                @Override
                public int compare(JSONObject left, JSONObject right) {
                    long leftStart = left.optLong("startAt", 0);
                    long rightStart = right.optLong("startAt", 0);
                    long leftNotify = left.optLong("notifyAt", leftStart - LEAD_MS);
                    long rightNotify = right.optLong("notifyAt", rightStart - LEAD_MS);
                    int byNotify = Long.compare(leftNotify, rightNotify);
                    return byNotify != 0
                        ? byNotify
                        : Long.compare(leftStart, rightStart);
                }
            }
        );
        if (result.size() > MAX_EVENTS) {
            return new ArrayList<>(result.subList(0, MAX_EVENTS));
        }
        return result;
    }

    private static List<JSONObject> loadEvents(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return parseAndFilter(preferences.getString(EVENTS, "[]"));
    }

    private static void assignNotificationId(
        JSONObject event,
        int index,
        Set<Integer> usedIds
    ) {
        try {
            int existing = event.optInt("notificationId", 0);
            if (existing > 0 && usedIds.add(existing)) return;
            String kind = event.optString("kind", "course");
            String stableKey = event.optString("id", "");
            if (stableKey.isEmpty()) {
                stableKey = kind + ":" + event.optLong("startAt", index) + ":" + event.optLong("notifyAt", 0);
            }
            int range = 20000;
            int base = "course".equals(kind) ? 25000 : 4400;
            int bucket = (stableKey.hashCode() & 0x7fffffff) % range;
            int candidate = base + bucket;
            int probes = 0;
            while (!usedIds.add(candidate) && probes < range) {
                bucket = (bucket + 1) % range;
                candidate = base + bucket;
                probes += 1;
            }
            event.put("notificationId", candidate);
        } catch (Exception ignored) {}
    }

    private static Set<Integer> notificationIdSet(JSONArray ids) {
        Set<Integer> result = new HashSet<>();
        for (int index = 0; index < ids.length(); index += 1) {
            int id = ids.optInt(index, 0);
            if (id > 0) result.add(id);
        }
        return result;
    }

    private static void cancelStaleNotifications(Context context, Set<Integer> nextIds) {
        SharedPreferences preferences =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<Integer> previousIds = new HashSet<>();
        boolean hadSavedEvents = false;
        try {
            JSONArray savedEvents = new JSONArray(preferences.getString(EVENTS, "[]"));
            hadSavedEvents = savedEvents.length() > 0;
            previousIds = notificationIdSet(
                new JSONArray(preferences.getString(NOTIFICATION_IDS, "[]"))
            );
        } catch (Exception ignored) {}

        NotificationManager manager =
            (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (previousIds.isEmpty()) {
            if (hadSavedEvents && !nextIds.contains(CourseReminderReceiver.NOTIFICATION_ID)) {
                manager.cancel(CourseReminderReceiver.NOTIFICATION_ID);
            }
            return;
        }
        for (int id : previousIds) {
            if (!nextIds.contains(id)) manager.cancel(id);
        }
    }

    private static void scheduleAll(
        Context context,
        List<JSONObject> events,
        int previousSlots
    ) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        cancelAll(context, alarms, previousSlots);
        long now = System.currentTimeMillis();
        JSONObject dismissed = loadDismissedMap(
            context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            now
        );
        int scheduledCount = 0;
        long lastScheduledNotifyAt = 0;
        long firstOverflowNotifyAt = Long.MAX_VALUE;
        for (JSONObject event : events) {
            String kind = event.optString("kind", "course");
            String eventId = event.optString("id", "");
            long startAt = event.optLong("startAt", 0);
            long endAt = event.optLong("endAt", 0);
            long notifyAt = event.optLong("notifyAt", startAt - LEAD_MS);
            long expireAt = event.optLong("expireAt", endAt);
            if (expireAt <= now) continue;
            if (!eventId.isEmpty() && dismissed.optLong(eventId, 0L) > now) continue;
            if (scheduledCount >= MAX_SCHEDULED_EVENTS) {
                firstOverflowNotifyAt = Math.min(firstOverflowNotifyAt, notifyAt);
                continue;
            }
            int eventBase = REQUEST_BASE + scheduledCount * REQUEST_STRIDE;
            long showAt = Math.max(notifyAt, now + 1000L);
            if (showAt < expireAt) {
                setExact(alarms, showAt, showIntent(context, event, eventBase));
            }

            if ("course".equals(kind)) {
                long updateAt = showAt + UPDATE_INTERVAL_MS;
                if (startAt > showAt && updateAt >= startAt) updateAt = startAt;
                if (updateAt > now && updateAt < expireAt) {
                    setExact(
                        alarms,
                        updateAt,
                        updateIntent(context, event, eventBase + 1)
                    );
                }
            }
            if (expireAt > now) {
                setExact(
                    alarms,
                    expireAt,
                    cancelIntent(context, event, eventBase + 2)
                );
            }
            lastScheduledNotifyAt = Math.max(lastScheduledNotifyAt, showAt);
            scheduledCount += 1;
        }
        if (firstOverflowNotifyAt < Long.MAX_VALUE) {
            long windowTarget = lastScheduledNotifyAt > REPLENISH_MARGIN_MS
                ? lastScheduledNotifyAt - REPLENISH_MARGIN_MS
                : now + MIN_REPLENISH_DELAY_MS;
            long beforeOverflow = firstOverflowNotifyAt > REPLENISH_MARGIN_MS
                ? firstOverflowNotifyAt - REPLENISH_MARGIN_MS
                : firstOverflowNotifyAt - 60_000L;
            long replenishAt = Math.min(
                Math.min(windowTarget, beforeOverflow),
                now + MAX_REPLENISH_DELAY_MS
            );
            replenishAt = Math.max(now + MIN_REPLENISH_DELAY_MS, replenishAt);
            if (replenishAt >= firstOverflowNotifyAt) {
                replenishAt = Math.max(now + 60_000L, firstOverflowNotifyAt - 60_000L);
            }
            setExact(alarms, replenishAt, replenishIntent(context));
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(REQUEST_SLOTS, scheduledCount)
            .putLong(LAST_RESTORE_AT, System.currentTimeMillis())
            .apply();
    }

    private static void cancelAll(
        Context context,
        AlarmManager alarms,
        int previousSlots
    ) {
        SharedPreferences preferences =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int previousVersion = preferences.getInt(SCHEDULE_VERSION, 0);
        if (previousVersion < 2 && previousSlots > 0) {
            // Drain the pre-2.0 two-code request range once.
            for (int i = 0; i < MAX_EVENTS; i += 1) {
                int legacyBase = REQUEST_BASE + i * 2;
                cancelExisting(alarms, context, CourseReminderReceiver.ACTION_SHOW, legacyBase);
                cancelExisting(alarms, context, CourseReminderReceiver.ACTION_CANCEL, legacyBase + 1);
            }
            cancelExisting(alarms, context, CourseReminderReceiver.ACTION_TEST, 5399);
            cancelExisting(alarms, context, CourseReminderReceiver.ACTION_TEST_CANCEL, 5398);
        }
        int requestSlots = Math.min(previousSlots, MAX_EVENTS);
        for (int i = 0; i < requestSlots; i += 1) {
            int eventBase = REQUEST_BASE + i * REQUEST_STRIDE;
            cancelExisting(alarms, context, CourseReminderReceiver.ACTION_SHOW, eventBase);
            cancelExisting(alarms, context, CourseReminderReceiver.ACTION_UPDATE, eventBase + 1);
            cancelExisting(alarms, context, CourseReminderReceiver.ACTION_CANCEL, eventBase + 2);
        }
        cancelExisting(alarms, context, CourseReminderReceiver.ACTION_REPLENISH, REQUEST_REPLENISH);
        preferences
            .edit()
            .putInt(SCHEDULE_VERSION, CURRENT_SCHEDULE_VERSION)
            .apply();
    }

    private static void cancelExisting(
        AlarmManager alarms,
        Context context,
        String action,
        int requestCode
    ) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(action);
        int flags = PendingIntent.FLAG_NO_CREATE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent existing = PendingIntent.getBroadcast(context, requestCode, intent, flags);
        if (existing != null) {
            alarms.cancel(existing);
            existing.cancel();
        }
    }

    static void scheduleNextMidnightWidgetRefresh(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        if (!WidgetDataStore.hasAnyActiveWidgets(app)) {
            cancelWidgetRefreshAlarms(app);
            return;
        }
        WidgetRefreshJobService.ensureScheduled(app);
        AlarmManager alarms =
            (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        scheduleNextAtHourMinute(
            alarms,
            app,
            CourseReminderReceiver.ACTION_WIDGET_MIDNIGHT_REFRESH,
            REQUEST_WIDGET_MIDNIGHT,
            0,
            0,
            5
        );
        scheduleNextAtHourMinute(
            alarms,
            app,
            CourseReminderReceiver.ACTION_WIDGET_SAFETY_REFRESH,
            REQUEST_WIDGET_MORNING,
            6,
            30,
            0
        );
        scheduleNextAtHourMinute(
            alarms,
            app,
            CourseReminderReceiver.ACTION_WIDGET_SAFETY_REFRESH,
            REQUEST_WIDGET_PRECLASS,
            7,
            50,
            0
        );
    }

    static void cancelWidgetRefreshAlarms(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        WidgetRefreshJobService.cancel(app);
        AlarmManager alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        int flags = PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE;
        int[] codes = { REQUEST_WIDGET_MIDNIGHT, REQUEST_WIDGET_MORNING, REQUEST_WIDGET_PRECLASS };
        String[] actions = {
            CourseReminderReceiver.ACTION_WIDGET_MIDNIGHT_REFRESH,
            CourseReminderReceiver.ACTION_WIDGET_SAFETY_REFRESH,
            CourseReminderReceiver.ACTION_WIDGET_SAFETY_REFRESH,
        };
        for (int i = 0; i < codes.length; i++) {
            Intent intent = new Intent(app, CourseReminderReceiver.class);
            intent.setAction(actions[i]);
            PendingIntent pi = PendingIntent.getBroadcast(app, codes[i], intent, flags);
            if (pi != null) {
                alarms.cancel(pi);
                pi.cancel();
            }
        }
    }

    private static void scheduleNextAtHourMinute(
        AlarmManager alarms,
        Context context,
        String action,
        int requestCode,
        int hour,
        int minute,
        int second
    ) {
        long now = System.currentTimeMillis();
        java.util.Calendar next = java.util.Calendar.getInstance();
        next.setTimeInMillis(now);
        next.set(java.util.Calendar.HOUR_OF_DAY, hour);
        next.set(java.util.Calendar.MINUTE, minute);
        next.set(java.util.Calendar.SECOND, second);
        next.set(java.util.Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= now + 5_000L) {
            next.add(java.util.Calendar.DAY_OF_MONTH, 1);
        }
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(action);
        PendingIntent pending = pendingBroadcast(context, intent, requestCode);
        setExact(alarms, next.getTimeInMillis(), pending);
    }

    private static PendingIntent replenishIntent(Context context) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(CourseReminderReceiver.ACTION_REPLENISH);
        return pendingBroadcast(context, intent, REQUEST_REPLENISH);
    }

    private static int savedEventCount(String raw) {
        try {
            return new JSONArray(raw == null ? "[]" : raw).length();
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static PendingIntent testIntent(
        Context context,
        String action,
        int requestCode
    ) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(action);
        return pendingBroadcast(context, intent, requestCode);
    }

    static void scheduleNextUpdate(
        Context context,
        JSONObject event,
        int requestCode
    ) {
        if (requestCode <= 0) return;
        long now = System.currentTimeMillis();
        long startAt = event.optLong("startAt", 0);
        long endAt = event.optLong("endAt", 0);
        long expireAt = event.optLong("expireAt", endAt);
        if (startAt <= now || expireAt <= now) return;
        long nextAt = now + UPDATE_INTERVAL_MS;
        if (nextAt >= startAt) nextAt = startAt;
        AlarmManager alarms =
            (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null || nextAt >= expireAt) return;
        setExact(alarms, nextAt, updateIntent(context, event, requestCode));
    }

    private static PendingIntent pendingBroadcast(Context context, Intent intent, int requestCode) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, requestCode, intent, flags);
    }

    private static PendingIntent showIntent(Context context, JSONObject event, int requestCode) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(CourseReminderReceiver.ACTION_SHOW);
        intent.putExtra(CourseReminderReceiver.EXTRA_EVENT, event.toString());
        intent.putExtra(
            CourseReminderReceiver.EXTRA_NOTIFICATION_ID,
            event.optInt("notificationId", CourseReminderReceiver.NOTIFICATION_ID)
        );
        return pendingBroadcast(context, intent, requestCode);
    }

    private static PendingIntent updateIntent(Context context, JSONObject event, int requestCode) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(CourseReminderReceiver.ACTION_UPDATE);
        intent.putExtra(CourseReminderReceiver.EXTRA_EVENT, event.toString());
        intent.putExtra(CourseReminderReceiver.EXTRA_UPDATE_REQUEST_CODE, requestCode);
        intent.putExtra(
            CourseReminderReceiver.EXTRA_NOTIFICATION_ID,
            event.optInt("notificationId", CourseReminderReceiver.NOTIFICATION_ID)
        );
        return pendingBroadcast(context, intent, requestCode);
    }

    private static PendingIntent cancelIntent(Context context, int requestCode) {
        return cancelIntent(
            context,
            CourseReminderReceiver.NOTIFICATION_ID,
            requestCode
        );
    }

    private static PendingIntent cancelIntent(
        Context context,
        JSONObject event,
        int requestCode
    ) {
        return cancelIntent(
            context,
            event.optInt("notificationId", CourseReminderReceiver.NOTIFICATION_ID),
            requestCode
        );
    }

    private static PendingIntent cancelIntent(
        Context context,
        int notificationId,
        int requestCode
    ) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(CourseReminderReceiver.ACTION_CANCEL);
        intent.putExtra(CourseReminderReceiver.EXTRA_NOTIFICATION_ID, notificationId);
        return pendingBroadcast(context, intent, requestCode);
    }

    private static void setExact(AlarmManager alarms, long at, PendingIntent intent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && !alarms.canScheduleExactAlarms()) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent);
            } else {
                alarms.setExact(AlarmManager.RTC_WAKEUP, at, intent);
            }
        } catch (Exception ignored) {
            try {
                alarms.set(AlarmManager.RTC_WAKEUP, at, intent);
            } catch (Exception ignoredAgain) {}
        }
    }
}
