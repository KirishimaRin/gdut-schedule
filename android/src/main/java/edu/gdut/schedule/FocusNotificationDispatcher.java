package edu.gdut.schedule;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;

import org.json.JSONObject;

import java.util.Locale;

/**
 * Routes reminders to the best supported notification renderer.
 *
 * HyperOS keeps its on-device-confirmed param_v2 path. OriginOS gets the
 * official notification.superx.* field shape as a best-effort local attempt;
 * the scene and system entitlement still decide whether it is shown. ColorOS
 * and other Android 16+ systems use the public promoted-notification API.
 * Everything else falls back to a normal high-priority notification.
 */
final class FocusNotificationDispatcher {
    static final String TEMPLATE_XIAOMI = "param_v2";
    static final String TEMPLATE_ORIGINOS = "originos-superx";
    static final String TEMPLATE_ORIGINOS_LIVE = "originos-live-update";
    static final String TEMPLATE_COLOROS = "coloros-live-update";
    static final String TEMPLATE_NATIVE = "native-live-updates";
    static final String TEMPLATE_STANDARD = "standard-notification";

    private static final String MODE_XIAOMI = "xiaomi";
    private static final String MODE_COLOROS = "coloros";
    private static final String MODE_ORIGINOS = "originos";
    private static final String MODE_AOSP = "aosp";
    private static final String MODE_STANDARD = "standard";

    private FocusNotificationDispatcher() {}

    static boolean showCourse(Context context, JSONObject event, int notificationId) {
        if (isXiaomi()) {
            return CourseFocusNotification.showCourse(context, event, notificationId);
        }
        if (isVivo()) {
            if (Build.VERSION.SDK_INT >= 36 && Boolean.TRUE.equals(canPostPromoted(context))) {
                return NativeLiveUpdateNotification.showCourse(context, event, notificationId);
            }
            return OriginOsNotification.showCourse(context, event, notificationId);
        }
        return NativeLiveUpdateNotification.showCourse(context, event, notificationId);
    }

    static boolean showTimedNotice(Context context, JSONObject event, int notificationId) {
        if (isXiaomi()) {
            return CourseFocusNotification.showTimedNotice(context, event, notificationId);
        }
        if (isVivo()) {
            if (Build.VERSION.SDK_INT >= 36 && Boolean.TRUE.equals(canPostPromoted(context))) {
                return NativeLiveUpdateNotification.showTimedNotice(
                    context,
                    event,
                    notificationId
                );
            }
            return OriginOsNotification.showTimedNotice(context, event, notificationId);
        }
        return NativeLiveUpdateNotification.showTimedNotice(
            context,
            event,
            notificationId
        );
    }

    static boolean showTest(Context context) {
        long now = System.currentTimeMillis();
        JSONObject event = new JSONObject();
        try {
            event.put("kind", "course");
            event.put("title", "即将上课（测试）");
            event.put("course", "数字图像处理");
            event.put("timeLabel", "08:30-10:05");
            event.put("room", "教2-527");
            event.put("content", "08:30-10:05 · 教2-527 · 数字图像处理");
            event.put("startAt", now + 12L * 60L * 1000L);
            event.put("endAt", now + 17L * 60L * 1000L);
        } catch (Exception ignored) {}
        return showCourse(context, event, CourseReminderReceiver.TEST_COURSE_NOTIFICATION_ID);
    }

    static boolean showExamTest(Context context) {
        JSONObject event = new JSONObject();
        try {
            event.put("kind", "exam-day");
            event.put("title", "考试 · 数字图像处理");
            event.put("chipLeft", "考·数字图像");
            event.put("chipRight", "教2-527");
            event.put("chipBadge", "16:00");
            event.put(
                "content",
                "考场  教2-527\n时间  2026年10月30日 16:00-18:00"
            );
            event.put("startAt", System.currentTimeMillis());
            event.put("endAt", System.currentTimeMillis() + 10L * 60L * 1000L);
            event.put("expireAt", System.currentTimeMillis() + 10L * 60L * 1000L);
        } catch (Exception ignored) {}
        return showTimedNotice(
            context,
            event,
            CourseReminderReceiver.TEST_EXAM_NOTIFICATION_ID
        );
    }

    static boolean showCourseDayTest(Context context) {
        JSONObject event = new JSONObject();
        try {
            event.put("kind", "course-day");
            event.put("title", "明日共 3 门课程");
            event.put("chipLeft", "明日 3 门课");
            event.put("chipRight", "首节 1-2节");
            event.put("chipBadge", "08:30");
            event.put(
                "content",
                "上午 1-2节 · 数字图像处理\n下午 5-6节 · 机器学习\n晚上 10-11节 · 现代通信网"
            );
            event.put("startAt", System.currentTimeMillis());
            event.put("endAt", System.currentTimeMillis() + 10L * 60L * 1000L);
            event.put("expireAt", System.currentTimeMillis() + 10L * 60L * 1000L);
        } catch (Exception ignored) {}
        return showTimedNotice(
            context,
            event,
            CourseReminderReceiver.TEST_COURSE_DAY_NOTIFICATION_ID
        );
    }

    static void cancel(Context context, int notificationId) {
        if (isVivo() && !(Build.VERSION.SDK_INT >= 36 && Boolean.TRUE.equals(canPostPromoted(context)))) {
            OriginOsNotification.cancel(context, notificationId);
            return;
        }
        NotificationManager manager =
            (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(notificationId);
    }

    static String vendorMode() {
        if (isXiaomi()) return MODE_XIAOMI;
        if (isOppoFamily()) return MODE_COLOROS;
        if (isVivo()) return MODE_ORIGINOS;
        return Build.VERSION.SDK_INT >= 36 ? MODE_AOSP : MODE_STANDARD;
    }

    static String focusTemplate() {
        if (isXiaomi()) return TEMPLATE_XIAOMI;
        if (isVivo()) {
            return Build.VERSION.SDK_INT >= 36 ? TEMPLATE_ORIGINOS_LIVE : TEMPLATE_ORIGINOS;
        }
        if (Build.VERSION.SDK_INT < 36) return TEMPLATE_STANDARD;
        return isOppoFamily() ? TEMPLATE_COLOROS : TEMPLATE_NATIVE;
    }

    static Boolean canPostPromoted(Context context) {
        if (Build.VERSION.SDK_INT < 36) return false;
        try {
            return Api36.canPostPromoted(context);
        } catch (Exception ignored) {
            return null;
        }
    }

    static boolean isXiaomi() {
        String device = identity();
        return device.contains("xiaomi")
            || device.contains("redmi")
            || device.contains("poco");
    }

    static boolean isOppoFamily() {
        String device = identity();
        return device.contains("oppo")
            || device.contains("oneplus")
            || device.contains("realme");
    }

    static boolean isVivo() {
        String device = identity();
        return device.contains("vivo") || device.contains("iqoo");
    }

    static boolean isHonor() {
        return identity().contains("honor");
    }

    static boolean isHuawei() {
        String device = identity();
        return device.contains("huawei") || device.contains("harmony");
    }

    static boolean isSamsung() {
        return identity().contains("samsung");
    }

    static String brandFamily() {
        if (isXiaomi()) return MODE_XIAOMI;
        if (isOppoFamily()) return MODE_COLOROS;
        if (isVivo()) return MODE_ORIGINOS;
        if (isHonor()) return "honor";
        if (isHuawei()) return "huawei";
        if (isSamsung()) return "samsung";
        return MODE_STANDARD;
    }

    private static String identity() {
        return (
            String.valueOf(Build.BRAND)
                + " "
                + String.valueOf(Build.MANUFACTURER)
        ).toLowerCase(Locale.ROOT);
    }

    /**
     * API 36 classes stay in a nested class so Android 6-15 never resolves the
     * promoted-notification types while loading the dispatcher.
     */
    static final class Api36 {
        private static final int FLAG_PROMOTED_ONGOING = 262144;
        private static final String PROMOTED_ONGOING_EXTRA =
            "android.requestPromotedOngoing";

        private Api36() {}

        static boolean canPostPromoted(Context context) {
            NotificationManager manager =
                (NotificationManager) context.getSystemService(
                    Context.NOTIFICATION_SERVICE
                );
            return manager != null && manager.canPostPromotedNotifications();
        }

        static void applyPromoted(
            Notification.Builder builder,
            String shortCriticalText,
            boolean useProgressStyle,
            int progress
        ) {
            builder.setShortCriticalText(shortCriticalText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setFlag(FLAG_PROMOTED_ONGOING, true);
            if (useProgressStyle) {
                int clamped = Math.max(0, Math.min(100, progress));
                builder.setProgress(100, clamped, false)
                    .setStyle(
                        new Notification.ProgressStyle()
                            .setStyledByProgress(false)
                            .setProgress(clamped)
                    );
            }
            Bundle extras = new Bundle();
            extras.putBoolean(PROMOTED_ONGOING_EXTRA, true);
            builder.addExtras(extras);
        }
    }
}
