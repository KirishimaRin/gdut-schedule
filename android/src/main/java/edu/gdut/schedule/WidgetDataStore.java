package edu.gdut.schedule;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

final class WidgetDataStore {
    private static final Object LOCK = new Object();
    private static final String PREFS = "gdut_widget_prefs";
    private static final String KEY_WIDGET_DATA = "widget_data";
    private static final String KEY_COMPLETED_IDS = "completed_task_ids";
    private static final String KEY_PINNED_TASK_ID = "pinned_task_id";
    private static final String KEY_WIDGET_BG_ENABLED = "widget_bg_enabled";
    private static final String KEY_WIDGET_BG_OPACITY = "widget_bg_opacity";
    private static final String KEY_WIDGET_SCRIM_ALPHA = "widget_scrim_alpha";
    private static final String KEY_WIDGET_SCALE = "widget_bg_scale";
    private static final String KEY_WIDGET_OFFSET_X = "widget_bg_offset_x";
    private static final String KEY_WIDGET_OFFSET_Y = "widget_bg_offset_y";
    private static final String KEY_LAST_RENDERED_DATE = "last_rendered_date_key";
    private static final String KEY_LAST_RENDERED_AT = "last_rendered_at";
    static final int DEFAULT_BG_OPACITY = 95;
    static final int DEFAULT_SCRIM_ALPHA = 35;

    private WidgetDataStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void saveWidgetData(Context context, String json) {
        if (context == null || json == null) return;
        synchronized (LOCK) {
            prefs(context).edit().putString(KEY_WIDGET_DATA, json).apply();
        }
        FocusScheduler.scheduleNextMidnightWidgetRefresh(context);
        refreshAllWidgets(context);
    }

    static JSONObject loadWidgetData(Context context) {
        String raw;
        synchronized (LOCK) {
            raw = prefs(context).getString(KEY_WIDGET_DATA, "");
        }
        try {
            if (raw == null || raw.isEmpty()) return new JSONObject();
            JSONObject data = new JSONObject(raw);
            return applyMidnightRollover(data);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private static JSONObject applyMidnightRollover(JSONObject data) {
        if (data == null) return new JSONObject();
        Calendar now = Calendar.getInstance();
        refreshTaskCountdowns(data, now);
        String todayKey = formatDateKey(now);
        Calendar tomorrowCal = Calendar.getInstance();
        tomorrowCal.setTimeInMillis(now.getTimeInMillis());
        tomorrowCal.add(Calendar.DAY_OF_MONTH, 1);
        String tomorrowKey = formatDateKey(tomorrowCal);

        JSONObject coursesByDate = data.optJSONObject("coursesByDate");
        if (coursesByDate != null) {
            try {
                JSONArray todayList = coursesByDate.optJSONArray(todayKey);
                if (todayList == null) todayList = new JSONArray();
                JSONArray tomorrowList = coursesByDate.optJSONArray(tomorrowKey);
                if (tomorrowList == null) tomorrowList = new JSONArray();
                data.put("courses", todayList);
                data.put("todayCourses", todayList);
                data.put("tomorrowCourses", tomorrowList);
                String dynamicWeekLabel = computeWeekLabel(data, now);
                if (!dynamicWeekLabel.isEmpty()) {
                    data.put("weekLabel", dynamicWeekLabel);
                }
                String dynamicTomorrowWeekLabel = computeWeekLabel(data, tomorrowCal);
                if (!dynamicTomorrowWeekLabel.isEmpty()) {
                    data.put("tomorrowWeekLabel", dynamicTomorrowWeekLabel);
                }
                data.put("dateKey", todayKey);
                data.put("tomorrowDateKey", tomorrowKey);
            } catch (Exception ignored) {}
            return data;
        }

        String savedDateKey = data.optString("dateKey", "");
        if (savedDateKey.isEmpty() || todayKey.equals(savedDateKey)) return data;
        try {
            String tomorrowDateKey = data.optString("tomorrowDateKey", "");
            if (todayKey.equals(tomorrowDateKey)) {
                JSONArray tomorrow = data.optJSONArray("tomorrowCourses");
                JSONArray rolledToday = tomorrow != null ? tomorrow : new JSONArray();
                data.put("courses", rolledToday);
                data.put("todayCourses", rolledToday);
                data.put("tomorrowCourses", new JSONArray());
                String nextWeekLabel = data.optString("tomorrowWeekLabel", "");
                if (!nextWeekLabel.isEmpty()) {
                    data.put("weekLabel", nextWeekLabel);
                }
            } else {
                data.put("courses", new JSONArray());
                data.put("todayCourses", new JSONArray());
                data.put("tomorrowCourses", new JSONArray());
                String dayText = weekdayLabel(now);
                data.put("weekLabel", dayText.isEmpty() ? "请打开课表同步" : dayText + " · 点击同步");
            }
        } catch (Exception ignored) {}
        return data;
    }

    private static String formatDateKey(Calendar cal) {
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        );
    }

    private static String weekdayLabel(Calendar cal) {
        String[] weekdays = { "", "周日", "周一", "周二", "周三", "周四", "周五", "周六" };
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        return dow >= 1 && dow <= 7 ? weekdays[dow] : "";
    }

    private static String computeWeekLabel(JSONObject data, Calendar target) {
        String dayText = weekdayLabel(target);
        String anchorDateKey = data.optString("anchorDateKey", "");
        int anchorWeek = data.optInt("anchorWeek", 0);
        if (anchorWeek <= 0 || anchorDateKey.length() != 10) {
            return dayText.isEmpty() ? "" : "当前学期 · " + dayText;
        }
        try {
            int ay = Integer.parseInt(anchorDateKey.substring(0, 4));
            int am = Integer.parseInt(anchorDateKey.substring(5, 7));
            int ad = Integer.parseInt(anchorDateKey.substring(8, 10));
            Calendar anchorCal = Calendar.getInstance();
            anchorCal.set(ay, am - 1, ad, 0, 0, 0);
            anchorCal.set(Calendar.MILLISECOND, 0);

            Calendar targetCal = Calendar.getInstance();
            targetCal.set(
                target.get(Calendar.YEAR),
                target.get(Calendar.MONTH),
                target.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0
            );
            targetCal.set(Calendar.MILLISECOND, 0);

            long diffDays = Math.round(
                (targetCal.getTimeInMillis() - anchorCal.getTimeInMillis()) / 86_400_000.0
            );
            int week = anchorWeek + (int) Math.floor(diffDays / 7.0);
            String prefix = week >= 1 ? ("第 " + week + " 周") : "当前学期";
            return dayText.isEmpty() ? prefix : (prefix + " · " + dayText);
        } catch (Exception ignored) {
            return dayText.isEmpty() ? "" : "当前学期 · " + dayText;
        }
    }

    private static void refreshTaskCountdowns(JSONObject data, Calendar now) {
        if (data == null || now == null) return;
        JSONArray tasks = data.optJSONArray("tasks");
        if (tasks == null || tasks.length() == 0) return;
        long nowMs = now.getTimeInMillis();
        Calendar todayCal = Calendar.getInstance();
        todayCal.setTimeInMillis(nowMs);
        todayCal.set(Calendar.HOUR_OF_DAY, 0);
        todayCal.set(Calendar.MINUTE, 0);
        todayCal.set(Calendar.SECOND, 0);
        todayCal.set(Calendar.MILLISECOND, 0);
        long todayMidnight = todayCal.getTimeInMillis();

        for (int i = 0; i < tasks.length(); i++) {
            JSONObject item = tasks.optJSONObject(i);
            if (item == null) continue;
            long dueAt = item.optLong("dueAt", 0L);
            String dueDate = item.optString("dueDate", "");
            if (dueAt <= 0L || dueDate.length() != 10) continue;
            try {
                int y = Integer.parseInt(dueDate.substring(0, 4));
                int m = Integer.parseInt(dueDate.substring(5, 7));
                int d = Integer.parseInt(dueDate.substring(8, 10));
                Calendar dueCal = Calendar.getInstance();
                dueCal.set(y, m - 1, d, 0, 0, 0);
                dueCal.set(Calendar.MILLISECOND, 0);
                long days = Math.round((dueCal.getTimeInMillis() - todayMidnight) / 86_400_000.0);
                long diffMs = dueAt - nowMs;
                String badge;
                String level;
                if (diffMs <= 0L) {
                    badge = "已逾期";
                    level = "urgent";
                } else if (days == 0L) {
                    long hours = Math.max(1L, (diffMs + 3_600_000L - 1L) / 3_600_000L);
                    badge = diffMs <= 2L * 3_600_000L ? ("剩" + hours + "时") : "今天";
                    level = "urgent";
                } else if (days == 1L) {
                    badge = "明天";
                    level = "soon";
                } else {
                    badge = "剩" + days + "天";
                    level = days <= 3L ? "soon" : "normal";
                }
                item.put("badge", badge);
                item.put("level", level);
            } catch (Exception ignored) {
            }
        }
    }

    static void markTaskCompleted(Context context, String taskId) {
        if (context == null || taskId == null || taskId.trim().isEmpty()) return;
        String cleanId = taskId.trim();
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            boolean newlyCompleted = false;
            try {
                JSONArray completed = new JSONArray(p.getString(KEY_COMPLETED_IDS, "[]"));
                boolean exists = false;
                for (int i = 0; i < completed.length(); i++) {
                    if (cleanId.equals(completed.optString(i))) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    completed.put(cleanId);
                    newlyCompleted = true;
                }
                p.edit().putString(KEY_COMPLETED_IDS, completed.toString()).apply();
            } catch (Exception ignored) {
                JSONArray fallback = new JSONArray();
                fallback.put(cleanId);
                newlyCompleted = true;
                p.edit().putString(KEY_COMPLETED_IDS, fallback.toString()).apply();
            }

            try {
                String raw = p.getString(KEY_WIDGET_DATA, "");
                if (raw != null && !raw.isEmpty()) {
                    JSONObject data = new JSONObject(raw);
                    JSONArray tasks = data.optJSONArray("tasks");
                    if (tasks != null) {
                        JSONArray remaining = new JSONArray();
                        boolean removedFromList = false;
                        for (int i = 0; i < tasks.length(); i++) {
                            JSONObject item = tasks.optJSONObject(i);
                            if (item != null && cleanId.equals(item.optString("id"))) {
                                removedFromList = true;
                            } else if (item != null) {
                                remaining.put(item);
                            }
                        }
                        if (removedFromList || newlyCompleted) {
                            data.put("tasks", remaining);
                            int prevCount = data.optInt("pendingCount", remaining.length());
                            boolean tasksTruncated = data.optBoolean(
                                "tasksTruncated",
                                tasks.length() >= 20
                            );
                            int nextCount =
                                (!tasksTruncated || remaining.length() == 0)
                                    ? remaining.length()
                                    : Math.max(remaining.length(), Math.max(0, prevCount - 1));
                            data.put("pendingCount", nextCount);
                            p.edit().putString(KEY_WIDGET_DATA, data.toString()).apply();
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        refreshAllWidgets(context);
    }

    static boolean hasCompletedTaskIds(Context context) {
        if (context == null) return false;
        synchronized (LOCK) {
            String raw = prefs(context).getString(KEY_COMPLETED_IDS, "");
            return raw != null && !raw.isEmpty() && !"[]".equals(raw);
        }
    }

    static String consumeCompletedTaskIds(Context context) {
        if (context == null) return "[]";
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            String raw = p.getString(KEY_COMPLETED_IDS, "[]");
            p.edit().remove(KEY_COMPLETED_IDS).apply();
            return raw == null || raw.isEmpty() ? "[]" : raw;
        }
    }

    static void setPinnedTaskId(Context context, String taskId) {
        if (context == null) return;
        String clean = taskId == null ? "" : taskId.trim();
        synchronized (LOCK) {
            prefs(context).edit().putString(KEY_PINNED_TASK_ID, clean).apply();
        }
    }

    static boolean clearPinnedTaskIfMatches(Context context, String taskId) {
        if (context == null) return false;
        String clean = taskId == null ? "" : taskId.trim();
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            String current = p.getString(KEY_PINNED_TASK_ID, "");
            if (current == null || current.isEmpty()) {
                return false;
            }
            if (!clean.isEmpty() && !current.equals(clean)) {
                return false;
            }
            p.edit().remove(KEY_PINNED_TASK_ID).apply();
            return true;
        }
    }

    static boolean isWidgetBgEnabled(Context context) {
        return context != null && prefs(context).getBoolean(KEY_WIDGET_BG_ENABLED, false);
    }

    static void setWidgetBgEnabled(Context context, boolean enabled) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_WIDGET_BG_ENABLED, enabled).apply();
        refreshAllWidgets(context);
    }

    static int getWidgetBgOpacity(Context context) {
        if (context == null) return DEFAULT_BG_OPACITY;
        return Math.max(0, Math.min(100, prefs(context).getInt(KEY_WIDGET_BG_OPACITY, DEFAULT_BG_OPACITY)));
    }

    static int getWidgetScrimAlpha(Context context) {
        if (context == null) return DEFAULT_SCRIM_ALPHA;
        return Math.max(0, Math.min(85, prefs(context).getInt(KEY_WIDGET_SCRIM_ALPHA, DEFAULT_SCRIM_ALPHA)));
    }

    static void setWidgetCrop(Context context, int scalePercent, int offsetX, int offsetY) {
        if (context == null) return;
        prefs(context).edit()
            .putInt(KEY_WIDGET_SCALE, Math.max(100, Math.min(250, scalePercent)))
            .putInt(KEY_WIDGET_OFFSET_X, Math.max(-100, Math.min(100, offsetX)))
            .putInt(KEY_WIDGET_OFFSET_Y, Math.max(-100, Math.min(100, offsetY)))
            .apply();
    }

    static int getWidgetScalePercent(Context context) {
        if (context == null) return 100;
        return Math.max(100, Math.min(250, prefs(context).getInt(KEY_WIDGET_SCALE, 100)));
    }

    static int getWidgetOffsetX(Context context) {
        if (context == null) return 0;
        return Math.max(-100, Math.min(100, prefs(context).getInt(KEY_WIDGET_OFFSET_X, 0)));
    }

    static int getWidgetOffsetY(Context context) {
        if (context == null) return 0;
        return Math.max(-100, Math.min(100, prefs(context).getInt(KEY_WIDGET_OFFSET_Y, 0)));
    }

    static void setWidgetAppearance(Context context, int bgOpacity, int scrimAlpha) {
        if (context == null) return;
        int clampedOpacity = Math.max(0, Math.min(100, bgOpacity));
        int clampedScrim = Math.max(0, Math.min(85, scrimAlpha));
        prefs(context).edit()
            .putInt(KEY_WIDGET_BG_OPACITY, clampedOpacity)
            .putInt(KEY_WIDGET_SCRIM_ALPHA, clampedScrim)
            .apply();
        refreshAllWidgets(context);
    }

    static String getWidgetAppearanceJson(Context context) {
        try {
            JSONObject obj = new JSONObject();
            boolean hasImage = isWidgetBgEnabled(context) && WidgetStyleHelper.widgetBgFile(context).exists();
            obj.put("hasImage", hasImage);
            obj.put("bgOpacity", getWidgetBgOpacity(context));
            obj.put("scrimAlpha", getWidgetScrimAlpha(context));
            obj.put("scalePercent", getWidgetScalePercent(context));
            obj.put("offsetX", getWidgetOffsetX(context));
            obj.put("offsetY", getWidgetOffsetY(context));
            return obj.toString();
        } catch (Exception ignored) {
            return "{}";
        }
    }

    static void clearAll(Context context) {
        if (context == null) return;
        synchronized (LOCK) {
            prefs(context).edit().clear().apply();
        }
        refreshAllWidgets(context);
    }

    static boolean hasAnyActiveWidgets(Context context) {
        if (context == null) return false;
        Context app = context.getApplicationContext();
        AppWidgetManager manager = AppWidgetManager.getInstance(app);
        if (manager == null) return false;
        Class<?>[] providers = {
            TodoCompactWidgetProvider.class,
            CourseCompactWidgetProvider.class,
            TodayTomorrowWidgetProvider.class,
            ThreeModuleCompactWidgetProvider.class,
            ThreeModuleLargeWidgetProvider.class,
            WeekGrid4x4WidgetProvider.class,
            DailyOverview4x4WidgetProvider.class,
        };
        for (Class<?> provider : providers) {
            try {
                int[] ids = manager.getAppWidgetIds(new ComponentName(app, provider));
                if (ids != null && ids.length > 0) return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    static boolean needsRefreshForToday(Context context) {
        if (context == null || !hasAnyActiveWidgets(context)) return false;
        String todayKey = formatDateKey(Calendar.getInstance());
        String lastDate;
        synchronized (LOCK) {
            lastDate = prefs(context).getString(KEY_LAST_RENDERED_DATE, "");
        }
        return !todayKey.equals(lastDate);
    }

    static boolean needsPeriodicRefresh(Context context) {
        if (context == null || !hasAnyActiveWidgets(context)) return false;
        if (needsRefreshForToday(context)) return true;
        long nowMs = System.currentTimeMillis();
        long lastRenderedAt;
        String raw;
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            lastRenderedAt = p.getLong(KEY_LAST_RENDERED_AT, 0L);
            raw = p.getString(KEY_WIDGET_DATA, "");
        }
        if (lastRenderedAt <= 0L || nowMs - lastRenderedAt < 25L * 60L * 1000L) {
            return false;
        }
        if (raw == null || raw.isEmpty()) return false;
        try {
            JSONObject data = new JSONObject(raw);
            JSONArray tasks = data.optJSONArray("tasks");
            if (tasks == null) return false;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject item = tasks.optJSONObject(i);
                if (item == null) continue;
                long dueAt = item.optLong("dueAt", 0L);
                if (dueAt <= 0L) continue;
                long diffMs = dueAt - nowMs;
                if (diffMs <= 26L * 60L * 60L * 1000L && diffMs >= -2L * 60L * 60L * 1000L) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    static void recordWidgetRendered(Context context) {
        if (context == null) return;
        String todayKey = formatDateKey(Calendar.getInstance());
        long nowMs = System.currentTimeMillis();
        synchronized (LOCK) {
            prefs(context)
                .edit()
                .putString(KEY_LAST_RENDERED_DATE, todayKey)
                .putLong(KEY_LAST_RENDERED_AT, nowMs)
                .apply();
        }
    }

    static void refreshAllWidgets(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        AppWidgetManager manager = AppWidgetManager.getInstance(app);
        if (manager == null) return;
        boolean updatedAny = false;
        try {
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, TodoCompactWidgetProvider.class));
            for (int id : ids) {
                try { TodoCompactWidgetProvider.updateWidget(app, manager, id); updatedAny = true; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        try {
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, CourseCompactWidgetProvider.class));
            for (int id : ids) {
                try { CourseCompactWidgetProvider.updateWidget(app, manager, id); updatedAny = true; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        try {
            int[] ids = manager.getAppWidgetIds(new ComponentName(app, TodayTomorrowWidgetProvider.class));
            for (int id : ids) {
                try { TodayTomorrowWidgetProvider.updateWidget(app, manager, id); updatedAny = true; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        try {
            int[] threeCompactIds = manager.getAppWidgetIds(new ComponentName(app, ThreeModuleCompactWidgetProvider.class));
            for (int id : threeCompactIds) {
                try { ThreeModuleCompactWidgetProvider.updateWidget(app, manager, id); updatedAny = true; } catch (Exception ignored) {}
            }
            ThreeModuleCompactWidgetProvider.notifyDataChanged(app, manager, threeCompactIds);
        } catch (Exception ignored) {}
        try {
            int[] threeLargeIds = manager.getAppWidgetIds(new ComponentName(app, ThreeModuleLargeWidgetProvider.class));
            for (int id : threeLargeIds) {
                try { ThreeModuleLargeWidgetProvider.updateWidget(app, manager, id); updatedAny = true; } catch (Exception ignored) {}
            }
            ThreeModuleLargeWidgetProvider.notifyDataChanged(app, manager, threeLargeIds);
        } catch (Exception ignored) {}
        try {
            int[] weekGridIds = manager.getAppWidgetIds(new ComponentName(app, WeekGrid4x4WidgetProvider.class));
            for (int id : weekGridIds) {
                try { WeekGrid4x4WidgetProvider.updateWidget(app, manager, id); updatedAny = true; } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        try {
            int[] daily4x4Ids = manager.getAppWidgetIds(new ComponentName(app, DailyOverview4x4WidgetProvider.class));
            for (int id : daily4x4Ids) {
                try { DailyOverview4x4WidgetProvider.updateWidget(app, manager, id); updatedAny = true; } catch (Exception ignored) {}
            }
            DailyOverview4x4WidgetProvider.notifyDataChanged(app, manager, daily4x4Ids);
        } catch (Exception ignored) {}
        if (updatedAny) {
            recordWidgetRendered(app);
        }
    }
}
