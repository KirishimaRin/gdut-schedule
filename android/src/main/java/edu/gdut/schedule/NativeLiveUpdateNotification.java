package edu.gdut.schedule;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

import org.json.JSONObject;

/**
 * Public Android 16 promoted-notification path used by ColorOS and as the
 * generic fallback. On older systems the same method posts a regular
 * notification and deliberately never touches API 36-only classes.
 */
final class NativeLiveUpdateNotification {
    private static final int CHIP_MAX_CHARS = 18;

    private NativeLiveUpdateNotification() {}

    static boolean showCourse(Context context, JSONObject event, int notificationId) {
        long now = System.currentTimeMillis();
        String course = event.optString(
            "course",
            event.optString("content", "课程提醒")
        );
        String timeLabel = event.optString("timeLabel", "");
        String room = event.optString("room", "");
        String countdown = countdownLabel(event.optLong("startAt", 0), now);
        String detail = joinNonEmpty(
            event.optString("content", ""),
            countdown
        );
        return post(
            context,
            notificationId,
            event.optString("title", "即将上课"),
            detail,
            course,
            joinNonEmpty(timeLabel, room),
            "course",
            event.optBoolean("silent", false),
            event
        );
    }

    static boolean showTimedNotice(
        Context context,
        JSONObject event,
        int notificationId
    ) {
        String left = event.optString(
            "chipLeft",
            event.optString("title", "提醒")
        );
        String right = joinNonEmpty(
            event.optString("chipRight", ""),
            event.optString("chipBadge", "")
        );
        return post(
            context,
            notificationId,
            event.optString("title", "提醒"),
            event.optString("content", right),
            left,
            right,
            event.optString("kind", "notice"),
            event.optBoolean("silent", false),
            event
        );
    }

    private static boolean post(
        Context context,
        int notificationId,
        String title,
        String detail,
        String chipLeft,
        String chipRight,
        String kind
    ) {
        return post(context, notificationId, title, detail, chipLeft, chipRight, kind, false, null);
    }

    private static boolean post(
        Context context,
        int notificationId,
        String title,
        String detail,
        String chipLeft,
        String chipRight,
        String kind,
        boolean silent,
        JSONObject event
    ) {
        try {
            CourseReminderReceiver.ensureChannel(context);
            Notification.Builder builder = CourseReminderReceiver.baseBuilder(context, silent)
                .setSmallIcon(CourseFocusNotification.smallIconResForKind(kind))
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(new Notification.BigTextStyle().bigText(detail))
                .setCategory(categoryFor(kind));
            CourseReminderReceiver.attachTaskActions(builder, context, event, notificationId);

            if (Build.VERSION.SDK_INT >= 36) {
                Boolean promoted = FocusNotificationDispatcher.canPostPromoted(context);
                if (Boolean.TRUE.equals(promoted)) {
                    boolean useProgress = "course".equals(kind);
                    int progress = useProgress ? computeCountdownProgress(event) : 0;
                    FocusNotificationDispatcher.Api36.applyPromoted(
                        builder,
                        chipText(chipLeft, chipRight),
                        useProgress,
                        progress
                    );
                }
            }

            NotificationManager manager =
                (NotificationManager) context.getSystemService(
                    Context.NOTIFICATION_SERVICE
                );
            if (manager == null || !manager.areNotificationsEnabled()) return false;
            manager.notify(notificationId, builder.build());
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String categoryFor(String kind) {
        if ("exam-day".equals(kind) || "exam-soon".equals(kind)) {
            return Notification.CATEGORY_EVENT;
        }
        if ("course-day".equals(kind)) {
            return Notification.CATEGORY_REMINDER;
        }
        return Notification.CATEGORY_EVENT;
    }

    private static String chipText(String left, String right) {
        String text = joinNonEmpty(left, right);
        if (text.isEmpty()) return "课程提醒";
        if (text.length() <= CHIP_MAX_CHARS) return text;
        return text.substring(0, CHIP_MAX_CHARS - 1) + "…";
    }

    private static int computeCountdownProgress(JSONObject event) {
        if (event == null) return 0;
        long startAt = event.optLong("startAt", 0);
        long notifyAt = event.optLong("notifyAt", startAt > 0 ? startAt - 30L * 60L * 1000L : 0);
        if (startAt <= notifyAt) return 100;
        long now = System.currentTimeMillis();
        if (now <= notifyAt) return 0;
        if (now >= startAt) return 100;
        return (int) Math.max(0L, Math.min(100L, ((now - notifyAt) * 100L) / (startAt - notifyAt)));
    }

    private static String countdownLabel(long startAt, long now) {
        if (startAt <= 0) return "";
        if (now >= startAt) return "上课中";
        long minutes = Math.max(1L, (startAt - now + 59_999L) / 60_000L);
        return "还有 " + minutes + " 分钟";
    }

    private static String joinNonEmpty(String... values) {
        StringBuilder out = new StringBuilder();
        for (String value : values) {
            if (value == null || value.isEmpty()) continue;
            if (out.length() > 0) out.append(" · ");
            out.append(value);
        }
        return out.toString();
    }
}
