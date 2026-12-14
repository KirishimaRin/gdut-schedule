package edu.gdut.schedule;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Bundle;

import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * OriginOS "Super Island" field shape. vivo's public notification document
 * describes the notification.superx.* extras and scene registration, but a
 * regular app still needs a compatible scene/entitlement for reliable display.
 * This class posts the notification normally and attempts the fields locally;
 * OriginOS itself decides whether to render the island.
 */
final class OriginOsNotification {
    // vivo's documented scene list has no course/exam scene. Keep this
    // best-effort attempt isolated from the normal notification fallback.
    private static final String SCENE = "TRAIN";
    private static final int OP_SHOW = 0;
    private static final int OP_END = 2;
    private static final int TEMPLATE_BASE_INFO = 1;
    private static final int ISLAND_LEFT_TEMPLATE = 1;
    private static final int ISLAND_RIGHT_TEXT_ICON = 4;
    private static final int CHIP_MAX_CHARS = 18;

    private OriginOsNotification() {}

    static boolean showCourse(Context context, JSONObject event, int notificationId) {
        long now = System.currentTimeMillis();
        String course = event.optString(
            "course",
            event.optString("content", "课程提醒")
        );
        String right = joinNonEmpty(
            event.optString("room", ""),
            event.optString("timeLabel", "")
        );
        String countdown = countdownLabel(event.optLong("startAt", 0), now);
        String detail = joinNonEmpty(event.optString("content", right), countdown);
        return post(
            context,
            notificationId,
            event.optString("title", "即将上课"),
            detail,
            course,
            right,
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

    static void cancel(Context context, int notificationId) {
        NotificationManager manager =
            (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE
            );
        if (manager == null) return;
        boolean active = false;
        try {
            for (android.service.notification.StatusBarNotification item : manager.getActiveNotifications()) {
                if (item.getId() == notificationId) {
                    active = true;
                    break;
                }
            }
        } catch (Exception ignored) {}
        if (active) {
            try {
                Notification.Builder builder = CourseReminderReceiver.baseBuilder(context, true)
                    .setSmallIcon(R.drawable.ic_notification)
                    .addExtras(buildEndExtras());
                manager.notify(notificationId, builder.build());
            } catch (Exception ignored) {
                // The graceful hint is optional; the cancel below is definitive.
            }
        }
        manager.cancel(notificationId);
    }

    private static boolean post(
        Context context,
        int notificationId,
        String title,
        String content,
        String leftText,
        String rightText,
        String kind,
        boolean silent,
        JSONObject event
    ) {
        try {
            CourseReminderReceiver.ensureChannel(context);
            NotificationManager manager =
                (NotificationManager) context.getSystemService(
                    Context.NOTIFICATION_SERVICE
                );
            if (manager == null || !manager.areNotificationsEnabled()) return false;
            registerScene(manager, context.getPackageName());

            int iconRes = CourseFocusNotification.iconResForKind(kind);
            Icon icon = Icon.createWithResource(context, iconRes);
            Notification.Builder builder = CourseReminderReceiver.baseBuilder(context, silent)
                .setSmallIcon(CourseFocusNotification.smallIconResForKind(kind))
                .setContentTitle(title)
                .setContentText(content)
                .setStyle(new Notification.BigTextStyle().bigText(content))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addExtras(
                    buildExtras(
                        title,
                        content,
                        title,
                        leftText,
                        rightText,
                        icon
                    )
                );
            CourseReminderReceiver.attachTaskActions(builder, context, event, notificationId);
            manager.notify(notificationId, builder.build());
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static Bundle buildExtras(
        String title,
        String content,
        String subText,
        String leftText,
        String rightText,
        Icon icon
    ) {
        Bundle out = new Bundle();
        out.putInt("notification.superx.operation", OP_SHOW);
        out.putBoolean("notification.superx.showNotify", true);
        out.putInt("notification.superx.template", TEMPLATE_BASE_INFO);
        out.putString("notification.superx.scene", SCENE);
        out.putInt("notification.superx.changedRecord", 0);

        Bundle baseInfos = new Bundle();
        baseInfos.putCharSequence("notification.superx.baseInfos.title", title);
        baseInfos.putCharSequence("notification.superx.baseInfos.content", content);
        baseInfos.putParcelable("notification.superx.baseInfos.icon", icon);
        if (subText != null && !subText.isEmpty()) {
            baseInfos.putInt("notification.superx.baseInfos.subInfo", 1);
            baseInfos.putString("notification.superx.baseInfos.subText", subText);
        }
        out.putBundle("notification.superx.baseInfos", baseInfos);

        Bundle capsule = new Bundle();
        capsule.putInt("notification.superx.capsule.state", 1);
        capsule.putCharSequence(
            "notification.superx.capsule.content",
            truncate(leftText, CHIP_MAX_CHARS)
        );
        capsule.putParcelable("notification.superx.capsule.icon", icon);
        out.putBundle("notification.superx.capsule", capsule);

        Bundle infos = new Bundle();
        infos.putString(
            "notification.superx.infos.describe",
            subText == null || subText.isEmpty() ? title : subText
        );
        infos.putString("notification.superx.infos.coreInfo", content);
        infos.putParcelable("notification.superx.infos.image", icon);
        out.putBundle("notification.superx.infos", infos);

        Bundle shortInfos = new Bundle();
        shortInfos.putString(
            "notification.superx.shortInfos.describeShort",
            subText == null || subText.isEmpty() ? title : subText
        );
        shortInfos.putString(
            "notification.superx.shortInfos.coreInfoShort",
            content
        );
        shortInfos.putParcelable("notification.superx.shortInfos.image", icon);
        out.putBundle("notification.superx.shortInfos", shortInfos);

        Bundle island = new Bundle();
        island.putInt("island.superx.leftTemplate", ISLAND_LEFT_TEMPLATE);
        island.putInt("island.superx.rightTemplate", ISLAND_RIGHT_TEXT_ICON);

        Bundle left = new Bundle();
        left.putString(
            "island.superx.leftInfo.content",
            truncate(leftText, CHIP_MAX_CHARS)
        );
        left.putParcelable("island.superx.leftInfo.icon", icon);
        island.putBundle("island.superx.leftInfo", left);

        Bundle right = new Bundle();
        right.putString(
            "island.superx.rightInfo.content",
            truncate(rightText, CHIP_MAX_CHARS)
        );
        right.putParcelable("island.superx.rightInfo.icon", icon);
        island.putBundle("island.superx.rightInfo", right);

        out.putBundle("notification.superx.island", island);
        return out;
    }

    static Bundle buildEndExtras() {
        Bundle out = new Bundle();
        out.putInt("notification.superx.operation", OP_END);
        return out;
    }

    private static void registerScene(
        NotificationManager manager,
        String packageName
    ) {
        try {
            Method method = NotificationManager.class.getMethod(
                "setSuperXInfosSceneList",
                List.class,
                List.class,
                List.class,
                List.class
            );
            List<String> scenes = new ArrayList<>();
            scenes.add(SCENE);
            List<String> enabled = new ArrayList<>();
            enabled.add("true");
            List<String> packages = new ArrayList<>();
            packages.add(packageName);
            List<String> packageEnabled = new ArrayList<>();
            packageEnabled.add("true");
            method.invoke(manager, scenes, enabled, packages, packageEnabled);
        } catch (Exception ignored) {
            // Non-vivo ROMs do not expose this hidden method.
        }
    }

    private static String truncate(String value, int maxChars) {
        String text = value == null ? "" : value.trim();
        if (text.length() <= maxChars) return text;
        return text.substring(0, maxChars - 1) + "…";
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
