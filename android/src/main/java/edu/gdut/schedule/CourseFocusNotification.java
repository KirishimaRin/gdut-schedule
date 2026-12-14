package edu.gdut.schedule;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.RelativeSizeSpan;
import android.text.style.TypefaceSpan;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

/**
 * Xiaomi HyperOS focus notification ("super island").
 *
 * Preserves the exact device-verified v1.7 HyperOS param_v2 skeleton:
 * BigTextStyle, MIUI param_v2 template, custom pill RemoteViews
 * (miui.focus.rvBar / rvBarNight), promoted-ongoing flag +
 * android.requestPromotedOngoing extra written both before and after build(),
 * and zero progress components (confirmed to blank out on HyperOS). Within those verified slots, applies Material 3 scene color-coding
 * (course blue, exam amber, tomorrow indigo), high-contrast circular island
 * icons, a concise pill badge, and room-first expanded text hierarchy.
 */
public final class CourseFocusNotification {
    private static final String FOCUS_PARAM = "miui.focus.param";
    private static final String FOCUS_PICS = "miui.focus.pics";
    private static final String FOCUS_IMAGE = "miui.focus.pic_imageText";
    private static final String FOCUS_TICKER = "miui.focus.pic_ticker";
    private static final String FOCUS_AOD = "miui.focus.pic_aod";
    private static final String FOCUS_TEXT_INFO = "miui.focus.paramtextInfo";
    private static final String STATUS_BAR_CONTENT_REMOTE = "miui.focus.rvBar";
    private static final String STATUS_BAR_CONTENT_REMOTE_NIGHT = "miui.focus.rvBarNight";
    private static final String PROMOTED_ONGOING_EXTRA = "android.requestPromotedOngoing";
    private static final int FLAG_PROMOTED_ONGOING = 262144;
    private static final long LEAD_MS = 30L * 60L * 1000L;
    // MIUI 胶囊是一段短文本；超过 7 个字符会被截断，而不是退回“有课”。
    private static final int CHIP_MAX_CHARS = 7;

    private static final String COLOR_COURSE_TITLE = "#0B57D0";
    private static final String COLOR_EXAM_TITLE = "#B06000";
    private static final String COLOR_TOMORROW_TITLE = "#174EA6";
    private static final String COLOR_CONTENT = "#444746";

    private CourseFocusNotification() {}

    static boolean showCourse(Context context, JSONObject event) {
        return showCourse(context, event, CourseReminderReceiver.NOTIFICATION_ID);
    }

    static boolean showCourse(Context context, JSONObject event, int notificationId) {
        try {
            long now = System.currentTimeMillis();
            String title = event.optString("title", "即将上课");
            String content = event.optString("content", "课程即将开始");
            String timeLabel = event.optString("timeLabel", "");
            String room = event.optString("room", "");
            String course = event.optString("course", content);
            long startAt = event.optLong("startAt", now + LEAD_MS);
            String countdown = countdownText(startAt, now);
            String shortBadge = shortCountdownBadge(startAt, now);
            String detail = formatCourseDetail(room, timeLabel, content);
            CharSequence styledDetail = styleCourseDetail(detail);
            String heading = course != null && !course.trim().isEmpty() ? course.trim() : title;
            String displayTitle = joinNonEmpty(heading, countdown);
            String pillMeta = room != null && !room.trim().isEmpty()
                ? room.trim()
                : shortStartTime(timeLabel);

            Notification.Builder builder = CourseReminderReceiver.baseBuilder(context)
                .setColor(Color.parseColor(COLOR_COURSE_TITLE))
                .setContentTitle(displayTitle)
                .setContentText(styledDetail)
                .setStyle(new Notification.BigTextStyle().bigText(styledDetail));
            if (Build.VERSION.SDK_INT >= 36) {
                Api36.setShortCriticalText(builder, chipText(course, timeLabel));
            }
            String params = buildIslandParams(
                displayTitle,
                timeLabel,
                room,
                course,
                displayTitle
            );
            Bundle statusBar = buildStatusBarText(
                context,
                course,
                pillMeta,
                shortBadge,
                "course"
            );
            return post(
                context,
                notificationId,
                builder,
                params,
                statusBar,
                R.drawable.ic_island_course
            );
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean showTimedNotice(
        Context context,
        JSONObject event,
        int notificationId
    ) {
        try {
            String kind = event.optString("kind", "notice");
            String title = event.optString("title", "提醒");
            String left = event.optString("chipLeft", "提醒");
            String right = event.optString("chipRight", "");
            String badge = event.optString("chipBadge", "");
            String detail = event.optString("content", right);
            CharSequence styledDetail = styleCourseDetail(detail);
            String accentHex = titleColorForKind(kind);
            boolean silent = event.optBoolean("silent", false);

            Notification.Builder builder = CourseReminderReceiver.baseBuilder(context, silent)
                .setSmallIcon(smallIconResForKind(kind))
                .setColor(Color.parseColor(accentHex))
                .setContentTitle(title)
                .setContentText(styledDetail)
                .setStyle(new Notification.BigTextStyle().bigText(styledDetail));
            CourseReminderReceiver.attachTaskActions(builder, context, event, notificationId);
            if (Build.VERSION.SDK_INT >= 36) {
                Api36.setShortCriticalText(builder, chipText(left, right));
            }
            String params = buildTimedNoticeParams(
                title,
                left,
                joinNonEmpty(right, badge),
                detail,
                kind
            );
            Bundle statusBar = buildStatusBarText(context, left, right, badge, kind);
            return post(
                context,
                notificationId,
                builder,
                params,
                statusBar,
                iconResForKind(kind)
            );
        } catch (Exception ignored) {
            return false;
        }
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
                "考场  教2-527\n时间  16:00-18:00"
            );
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
        } catch (Exception ignored) {}
        return showTimedNotice(
            context,
            event,
            CourseReminderReceiver.TEST_COURSE_DAY_NOTIFICATION_ID
        );
    }

    static boolean showTest(Context context) {
        return showTest(context, CourseReminderReceiver.NOTIFICATION_ID);
    }

    static boolean showTest(Context context, int notificationId) {
        JSONObject event = new JSONObject();
        try {
            long now = System.currentTimeMillis();
            event.put("kind", "course");
            event.put("title", "上课提醒 · 测试");
            event.put("course", "数字图像处理");
            event.put("room", "教2-527");
            event.put("timeLabel", "08:30-10:05");
            event.put("content", "08:30-10:05 · 教2-527 · 数字图像处理");
            event.put("startAt", now + 12L * 60L * 1000L);
        } catch (Exception ignored) {}
        return showCourse(context, event, notificationId);
    }

    private static boolean post(
        Context context,
        int notificationId,
        Notification.Builder builder,
        String params,
        Bundle statusBar,
        int iconRes
    ) {
        try {
            Bundle pictures = new Bundle();
            pictures.putParcelable(FOCUS_IMAGE, Icon.createWithResource(context, iconRes));
            pictures.putParcelable(FOCUS_TICKER, Icon.createWithResource(context, iconRes));
            pictures.putParcelable(FOCUS_AOD, Icon.createWithResource(context, iconRes));

            Bundle extras = new Bundle();
            extras.putBundle(FOCUS_PICS, pictures);
            extras.putString(FOCUS_PARAM, params);
            if (Build.VERSION.SDK_INT >= 36) {
                extras.putBoolean(PROMOTED_ONGOING_EXTRA, true);
                Api36.markPromotedOngoing(builder, FLAG_PROMOTED_ONGOING);
            }
            if (statusBar != null) extras.putAll(statusBar);
            builder.addExtras(extras);

            Notification notification = builder.build();
            // HyperOS reads the focus fields off the built notification; write
            // them once more so nothing the builder drops can break the island.
            notification.extras.putBundle(FOCUS_PICS, pictures);
            notification.extras.putString(FOCUS_PARAM, params);
            if (Build.VERSION.SDK_INT >= 36) {
                notification.extras.putBoolean(PROMOTED_ONGOING_EXTRA, true);
            }
            if (statusBar != null) notification.extras.putAll(statusBar);

            NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null || !manager.areNotificationsEnabled()) return false;
            manager.notify(notificationId, notification);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static Bundle buildStatusBarText(
        Context context,
        String left,
        String right,
        String badge,
        String kind
    ) {
        Bundle statusBar = new Bundle();
        statusBar.putParcelable(
            STATUS_BAR_CONTENT_REMOTE,
            statusBarView(context, left, right, badge, kind, false));
        statusBar.putParcelable(
            STATUS_BAR_CONTENT_REMOTE_NIGHT,
            statusBarView(context, left, right, badge, kind, true));
        return statusBar;
    }

    private static RemoteViews statusBarView(
        Context context,
        String left,
        String right,
        String badge,
        String kind,
        boolean night
    ) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.focus_status_bar);
        boolean isExam = isExamKind(kind);
        views.setTextViewText(R.id.focus_status_course, left == null ? "" : left);
        views.setTextViewText(R.id.focus_status_meta, right == null ? "" : right);
        int courseColor = night ? Color.WHITE : Color.parseColor("#1F1F1F");
        int metaColor = night ? Color.parseColor("#D1D5DB") : Color.parseColor("#444746");
        views.setTextColor(R.id.focus_status_course, courseColor);
        views.setTextColor(R.id.focus_status_meta, metaColor);
        views.setViewVisibility(
            R.id.focus_status_meta,
            right == null || right.trim().isEmpty() ? View.GONE : View.VISIBLE
        );

        String trimmedBadge = badge == null ? "" : badge.trim();
        if (trimmedBadge.isEmpty()) {
            views.setViewVisibility(R.id.focus_status_badge, View.GONE);
        } else {
            views.setViewVisibility(R.id.focus_status_badge, View.VISIBLE);
            views.setTextViewText(R.id.focus_status_badge, trimmedBadge);
            int badgeTextColor = isExam
                ? Color.parseColor(night ? "#FDD663" : "#B06000")
                : Color.parseColor(night ? "#A8C7FA" : "#0B57D0");
            int badgeBgRes = isExam
                ? (night ? R.drawable.bg_focus_badge_exam_night : R.drawable.bg_focus_badge_exam_day)
                : (night ? R.drawable.bg_focus_badge_course_night : R.drawable.bg_focus_badge_course_day);
            views.setTextColor(R.id.focus_status_badge, badgeTextColor);
            views.setInt(R.id.focus_status_badge, "setBackgroundResource", badgeBgRes);
        }
        return views;
    }

    private static String buildIslandParams(
        String title,
        String timeLabel,
        String room,
        String course,
        String frontTitle
    ) {
        try {
            JSONObject textInfo = new JSONObject();
            textInfo.put("frontTitle", frontTitle);
            textInfo.put("title", course);
            textInfo.put("content", joinNonEmpty(room, shortStartTime(timeLabel)));
            textInfo.put("useHighLight", false);

            JSONObject picInfo = new JSONObject();
            picInfo.put("type", 1);
            picInfo.put("pic", FOCUS_IMAGE);

            JSONObject imageTextLeft = new JSONObject();
            imageTextLeft.put("type", 1);
            imageTextLeft.put("picInfo", picInfo);
            imageTextLeft.put("textInfo", textInfo);
            imageTextLeft.put(FOCUS_TEXT_INFO, textInfo);

            JSONObject bigIslandArea = new JSONObject();
            bigIslandArea.put("imageTextInfoLeft", imageTextLeft);

            JSONObject smallIslandArea = new JSONObject();
            smallIslandArea.put("picInfo", picInfo);

            JSONObject paramIsland = new JSONObject();
            paramIsland.put("islandProperty", 1);
            paramIsland.put("dismissIsland", false);
            paramIsland.put("bigIslandArea", bigIslandArea);
            paramIsland.put("smallIslandArea", smallIslandArea);

            JSONObject baseInfo = new JSONObject();
            baseInfo.put("title", title);
            baseInfo.put("content", joinNonEmpty(room, timeLabel));
            baseInfo.put("colorTitle", COLOR_COURSE_TITLE);
            baseInfo.put("colorContent", COLOR_CONTENT);
            baseInfo.put("type", 2);

            JSONObject paramV2 = new JSONObject();
            paramV2.put("protocol", 1);
            paramV2.put("scene", "template_v2");
            paramV2.put("business", "course");
            paramV2.put("enableFloat", true);
            paramV2.put("updatable", true);
            paramV2.put("islandFirstFloat", true);
            paramV2.put("filterWhenNoPermission", false);
            paramV2.put("ticker", joinNonEmpty(course, room));
            paramV2.put("tickerPic", FOCUS_TICKER);
            paramV2.put("aodTitle", title);
            paramV2.put("aodPic", FOCUS_AOD);
            paramV2.put("param_island", paramIsland);
            paramV2.put("baseInfo", baseInfo);

            return new JSONObject().put("param_v2", paramV2).toString();
        } catch (Exception ignored) {
            return "{\"param_v2\":{\"protocol\":1,\"business\":\"course\",\"param_island\":{},\"baseInfo\":{}}}";
        }
    }

    private static String buildTimedNoticeParams(
        String title,
        String left,
        String right,
        String detail,
        String kind
    ) {
        try {
            JSONObject textInfo = new JSONObject();
            textInfo.put("frontTitle", title);
            textInfo.put("title", left);
            textInfo.put("content", right);
            textInfo.put("useHighLight", false);

            JSONObject picInfo = new JSONObject();
            picInfo.put("type", 1);
            picInfo.put("pic", FOCUS_IMAGE);

            JSONObject imageTextLeft = new JSONObject();
            imageTextLeft.put("type", 1);
            imageTextLeft.put("picInfo", picInfo);
            imageTextLeft.put("textInfo", textInfo);
            imageTextLeft.put(FOCUS_TEXT_INFO, textInfo);

            JSONObject bigIslandArea = new JSONObject();
            bigIslandArea.put("imageTextInfoLeft", imageTextLeft);

            JSONObject smallIslandArea = new JSONObject();
            smallIslandArea.put("picInfo", picInfo);

            JSONObject paramIsland = new JSONObject();
            paramIsland.put("islandProperty", 1);
            paramIsland.put("dismissIsland", false);
            paramIsland.put("bigIslandArea", bigIslandArea);
            paramIsland.put("smallIslandArea", smallIslandArea);

            JSONObject baseInfo = new JSONObject();
            baseInfo.put("title", title);
            baseInfo.put("content", detail);
            baseInfo.put("colorTitle", titleColorForKind(kind));
            baseInfo.put("colorContent", COLOR_CONTENT);
            baseInfo.put("type", 2);

            JSONObject paramV2 = new JSONObject();
            paramV2.put("protocol", 1);
            paramV2.put("scene", "template_v2");
            paramV2.put(
                "business",
                isExamKind(kind) ? "exam" : "course_plan"
            );
            paramV2.put("enableFloat", true);
            paramV2.put("updatable", true);
            paramV2.put("islandFirstFloat", true);
            paramV2.put("filterWhenNoPermission", false);
            paramV2.put("ticker", joinNonEmpty(title, right));
            paramV2.put("tickerPic", FOCUS_TICKER);
            paramV2.put("aodTitle", title);
            paramV2.put("aodPic", FOCUS_AOD);
            paramV2.put("param_island", paramIsland);
            paramV2.put("baseInfo", baseInfo);

            return new JSONObject().put("param_v2", paramV2).toString();
        } catch (Exception ignored) {
            return "{\"param_v2\":{\"protocol\":1,\"business\":\"notice\",\"param_island\":{},\"baseInfo\":{}}}";
        }
    }

    private static boolean isExamKind(String kind) {
        return "exam-day".equals(kind) || "exam-soon".equals(kind);
    }

    private static String titleColorForKind(String kind) {
        if ("task-sprint".equals(kind)) return "#B3261E";
        if ("task-day".equals(kind) || isExamKind(kind)) return COLOR_EXAM_TITLE;
        if ("course-day".equals(kind)) return COLOR_TOMORROW_TITLE;
        return COLOR_COURSE_TITLE;
    }

    static int iconResForKind(String kind) {
        if (isExamKind(kind) || (kind != null && kind.startsWith("task-"))) {
            return R.drawable.ic_island_exam;
        }
        if ("course-day".equals(kind)) return R.drawable.ic_island_tomorrow;
        return R.drawable.ic_island_course;
    }

    static int smallIconResForKind(String kind) {
        if (isExamKind(kind) || (kind != null && kind.startsWith("task-"))) {
            return R.drawable.ic_notification_exam;
        }
        if ("course-day".equals(kind)) return R.drawable.ic_notification_tomorrow;
        return R.drawable.ic_notification;
    }

    private static String formatCourseDetail(String room, String timeLabel, String fallback) {
        String cleanRoom = room == null ? "" : room.trim();
        String cleanTime = timeLabel == null ? "" : timeLabel.trim();
        if (!cleanRoom.isEmpty() && !cleanTime.isEmpty()) {
            return "教室  " + cleanRoom + "\n时间  " + cleanTime;
        }
        if (!cleanRoom.isEmpty()) {
            return "教室  " + cleanRoom;
        }
        if (!cleanTime.isEmpty()) {
            return "时间  " + cleanTime;
        }
        return fallback == null ? "" : fallback.trim();
    }

    private static String shortStartTime(String timeLabel) {
        if (timeLabel == null) return "";
        String clean = timeLabel.trim();
        int dash = clean.indexOf('-');
        return dash > 0 ? clean.substring(0, dash).trim() : clean;
    }

    private static String chipText(String course, String timeLabel) {
        // 始终显示课程名：以前超过 7 个字符会退回时间或“有课”，于是同一门课
        // 有时显示名字、有时显示“有课”。现在改成截断，胶囊文字保持稳定。
        String name = course == null ? "" : course.trim();
        if (name.isEmpty()) name = timeLabel == null ? "" : timeLabel.trim();
        if (name.isEmpty()) return "有课";
        if (name.length() <= CHIP_MAX_CHARS) return name;
        return name.substring(0, CHIP_MAX_CHARS - 1) + "…";
    }

    private static CharSequence styleCourseDetail(String detail) {
        String text = detail == null ? "" : detail.trim();
        if (text.isEmpty()) return "";
        SpannableStringBuilder styled = new SpannableStringBuilder(text);
        int firstBreak = text.indexOf('\n');
        int highlightEnd = firstBreak > 0 ? firstBreak : styled.length();
        int flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE;
        styled.setSpan(new RelativeSizeSpan(1.08f), 0, highlightEnd, flags);
        styled.setSpan(new TypefaceSpan("sans-serif-medium"), 0, highlightEnd, flags);
        return styled;
    }

    private static String countdownText(long startAt, long now) {
        if (startAt <= 0) return "";
        if (now >= startAt) return "上课中";
        long minutes = minutesLeft(startAt, now);
        return "还有 " + minutes + " 分钟";
    }

    private static String shortCountdownBadge(long startAt, long now) {
        if (startAt <= 0) return "";
        if (now >= startAt) return "上课中";
        long minutes = minutesLeft(startAt, now);
        return minutes + "分";
    }

    private static long minutesLeft(long startAt, long now) {
        return Math.max(1L, (startAt - now + 59_999L) / 60_000L);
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

    private static final class Api36 {
        private Api36() {}

        static void setShortCriticalText(Notification.Builder builder, String text) {
            builder.setShortCriticalText(text);
        }

        static void markPromotedOngoing(Notification.Builder builder, int flag) {
            builder.setOngoing(true)
                .setOnlyAlertOnce(true)
                .setFlag(flag, true);
        }
    }
}
