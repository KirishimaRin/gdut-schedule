package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * 4x4 Weekly Grid home-screen widget (4 days x 4 major periods) with on-widget
 * pagination buttons for switching Mon-Thu / Thu-Sun and daytime / evening slots.
 * Uses pure static RemoteViews (no RemoteViewsService) for 100% offline reliability.
 */
public class WeekGrid4x4WidgetProvider extends AppWidgetProvider {
    static final String ACTION_NAVIGATE = "edu.gdut.schedule.WEEK_GRID_NAV";
    private static final String EXTRA_WIDGET_ID = "widget_id";
    private static final String EXTRA_NAV_KIND = "nav_kind";
    private static final String PREFS = "gdut_widget_4x4_state";

    private static final String[] DAY_LABELS = {
        "周一", "周二", "周三", "周四", "周五", "周六", "周日"
    };
    private static final String[] SLOT_TIMES = {
        "08:30\n10:05",
        "10:25\n12:00",
        "13:50\n15:25",
        "15:30\n18:05",
        "18:30\n20:05",
        "20:10\n20:55",
    };

    private static final int[] DAY_HEAD_IDS = {
        R.id.wg_day_0, R.id.wg_day_1, R.id.wg_day_2, R.id.wg_day_3
    };
    private static final int[] TIME_IDS = {
        R.id.wg_time_r0, R.id.wg_time_r1, R.id.wg_time_r2, R.id.wg_time_r3
    };
    private static final int[][] CELL_IDS = {
        { R.id.wg_cell_r0_c0, R.id.wg_cell_r0_c1, R.id.wg_cell_r0_c2, R.id.wg_cell_r0_c3 },
        { R.id.wg_cell_r1_c0, R.id.wg_cell_r1_c1, R.id.wg_cell_r1_c2, R.id.wg_cell_r1_c3 },
        { R.id.wg_cell_r2_c0, R.id.wg_cell_r2_c1, R.id.wg_cell_r2_c2, R.id.wg_cell_r2_c3 },
        { R.id.wg_cell_r3_c0, R.id.wg_cell_r3_c1, R.id.wg_cell_r3_c2, R.id.wg_cell_r3_c3 },
    };
    private static final int[][] NAME_IDS = {
        { R.id.wg_name_r0_c0, R.id.wg_name_r0_c1, R.id.wg_name_r0_c2, R.id.wg_name_r0_c3 },
        { R.id.wg_name_r1_c0, R.id.wg_name_r1_c1, R.id.wg_name_r1_c2, R.id.wg_name_r1_c3 },
        { R.id.wg_name_r2_c0, R.id.wg_name_r2_c1, R.id.wg_name_r2_c2, R.id.wg_name_r2_c3 },
        { R.id.wg_name_r3_c0, R.id.wg_name_r3_c1, R.id.wg_name_r3_c2, R.id.wg_name_r3_c3 },
    };
    private static final int[][] ROOM_IDS = {
        { R.id.wg_room_r0_c0, R.id.wg_room_r0_c1, R.id.wg_room_r0_c2, R.id.wg_room_r0_c3 },
        { R.id.wg_room_r1_c0, R.id.wg_room_r1_c1, R.id.wg_room_r1_c2, R.id.wg_room_r1_c3 },
        { R.id.wg_room_r2_c0, R.id.wg_room_r2_c1, R.id.wg_room_r2_c2, R.id.wg_room_r2_c3 },
        { R.id.wg_room_r3_c0, R.id.wg_room_r3_c1, R.id.wg_room_r3_c2, R.id.wg_room_r3_c3 },
    };
    private static final int[] PALETTE_BG = {
        R.drawable.bg_widget_grid_blue,
        R.drawable.bg_widget_grid_orange,
        R.drawable.bg_widget_grid_teal,
        R.drawable.bg_widget_grid_amber,
        R.drawable.bg_widget_grid_pink,
        R.drawable.bg_widget_grid_purple,
    };
    private static final int[] PALETTE_TEXT = {
        0xFF1D5FC4,
        0xFFC85A17,
        0xFF0F766E,
        0xFFB4690E,
        0xFFBE185D,
        0xFF6D28D9,
    };
    private static final int[] PALETTE_TEXT_NIGHT = {
        0xFF93C5FD,
        0xFFFDBA74,
        0xFF5EEAD4,
        0xFFFCD34D,
        0xFFF9A8D4,
        0xFFC4B5FD,
    };

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        FocusScheduler.scheduleNextMidnightWidgetRefresh(context);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        if (appWidgetIds == null) return;
        for (int appWidgetId : appWidgetIds) {
            updateWidget(context, manager, appWidgetId);
        }
        WidgetDataStore.recordWidgetRendered(context);
        FocusScheduler.scheduleNextMidnightWidgetRefresh(context);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        super.onDeleted(context, appWidgetIds);
        if (context == null || appWidgetIds == null) return;
        SharedPreferences.Editor editor = prefs(context).edit();
        for (int id : appWidgetIds) {
            editor.remove("wg_day_" + id)
                .remove("wg_slot_" + id)
                .remove("wg_date_" + id);
        }
        editor.apply();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (context == null || intent == null) return;
        if (!ACTION_NAVIGATE.equals(intent.getAction())) return;
        int widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        String kind = intent.getStringExtra(EXTRA_NAV_KIND);
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID || kind == null) return;
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (!isOwnedWidgetId(context, manager, widgetId)) return;

        SharedPreferences p = prefs(context);
        Calendar now = Calendar.getInstance();
        String todayKey = formatDateKey(now);
        int todayIdx = todayDayIndex(now);
        int dayPage = p.getInt("wg_day_" + widgetId, todayIdx >= 4 ? 1 : 0);
        int slotPage = p.getInt("wg_slot_" + widgetId, 0);

        if ("prev_day".equals(kind)) dayPage = 0;
        else if ("next_day".equals(kind)) dayPage = 1;
        else if ("prev_slot".equals(kind)) slotPage = 0;
        else if ("next_slot".equals(kind)) slotPage = 1;

        p.edit()
            .putInt("wg_day_" + widgetId, dayPage)
            .putInt("wg_slot_" + widgetId, slotPage)
            .putString("wg_date_" + widgetId, todayKey)
            .apply();

        if (manager != null) {
            updateWidget(context, manager, widgetId);
        }
    }

    private static boolean isOwnedWidgetId(Context context, AppWidgetManager manager, int widgetId) {
        if (manager == null) return false;
        int[] ids = manager.getAppWidgetIds(new android.content.ComponentName(context, WeekGrid4x4WidgetProvider.class));
        if (ids == null) return false;
        for (int id : ids) {
            if (id == widgetId) return true;
        }
        return false;
    }

    @Override
    public void onDisabled(Context context) {
        super.onDisabled(context);
        if (!WidgetDataStore.hasAnyActiveWidgets(context)) {
            FocusScheduler.cancelWidgetRefreshAlarms(context);
        }
    }

    static void updateWidget(Context context, AppWidgetManager manager, int appWidgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_week_grid_4x4);
        WidgetStyleHelper.applyWidgetBackground(
            context,
            views,
            R.id.widget_wg_root,
            R.id.widget_wg_bg_image,
            R.id.widget_wg_bg_scrim
        );

        JSONObject data = WidgetDataStore.loadWidgetData(context);
        Calendar now = Calendar.getInstance();
        String todayKey = formatDateKey(now);
        int todayIdx = todayDayIndex(now);

        SharedPreferences p = prefs(context);
        String savedDate = p.getString("wg_date_" + appWidgetId, "");
        int dayPage;
        int slotPage;
        if (!todayKey.equals(savedDate)) {
            dayPage = todayIdx >= 4 ? 1 : 0;
            slotPage = 0;
        } else {
            dayPage = p.getInt("wg_day_" + appWidgetId, todayIdx >= 4 ? 1 : 0);
            slotPage = p.getInt("wg_slot_" + appWidgetId, 0);
        }

        int startDay = dayPage == 0 ? 0 : 3;
        int startSlot = slotPage == 0 ? 0 : 2;

        String weekLabel = data.optString("weekLabel", "广工课表");
        views.setTextViewText(R.id.widget_wg_week, weekLabel);
        views.setTextViewText(
            R.id.widget_wg_range,
            DAY_LABELS[startDay] + "–" + DAY_LABELS[startDay + 3]
                + (slotPage == 0 ? " · 上午/下午" : " · 下午/晚上")
        );

        int accentColor = context.getColor(R.color.widget_accent);
        int secondaryColor = context.getColor(R.color.widget_text_secondary);

        // Compute Monday of the current week.
        Calendar monday = (Calendar) now.clone();
        monday.add(Calendar.DAY_OF_MONTH, -todayIdx);

        JSONObject coursesByDate = data.optJSONObject("coursesByDate");
        JSONArray fallbackToday = data.optJSONArray("todayCourses");
        if (fallbackToday == null) fallbackToday = data.optJSONArray("courses");
        JSONArray fallbackTomorrow = data.optJSONArray("tomorrowCourses");
        Calendar tomorrowCal = (Calendar) now.clone();
        tomorrowCal.add(Calendar.DAY_OF_MONTH, 1);
        String tomorrowKey = formatDateKey(tomorrowCal);

        // Build 4x4 grid lookup for the visible 4 days.
        JSONObject[][] grid = new JSONObject[4][4];
        for (int c = 0; c < 4; c++) {
            int dayIdx = startDay + c;
            views.setTextViewText(DAY_HEAD_IDS[c], DAY_LABELS[dayIdx]);
            views.setTextColor(DAY_HEAD_IDS[c], dayIdx == todayIdx ? accentColor : secondaryColor);

            Calendar colCal = (Calendar) monday.clone();
            colCal.add(Calendar.DAY_OF_MONTH, dayIdx);
            String colDateKey = formatDateKey(colCal);
            JSONArray dayCourses = null;
            if (coursesByDate != null) {
                dayCourses = coursesByDate.optJSONArray(colDateKey);
            } else if (colDateKey.equals(todayKey)) {
                dayCourses = fallbackToday;
            } else if (colDateKey.equals(tomorrowKey)) {
                dayCourses = fallbackTomorrow;
            }
            if (dayCourses == null) continue;

            for (int i = 0; i < dayCourses.length(); i++) {
                JSONObject item = dayCourses.optJSONObject(i);
                if (item == null) continue;
                int[] range = parseSlotRange(item);
                for (int s = range[0]; s <= range[1]; s++) {
                    int row = s - startSlot;
                    if (row >= 0 && row < 4 && grid[row][c] == null) {
                        grid[row][c] = item;
                    }
                }
            }
        }

        boolean isNight =
            (context.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int[] paletteText = isNight ? PALETTE_TEXT_NIGHT : PALETTE_TEXT;

        for (int r = 0; r < 4; r++) {
            views.setTextViewText(TIME_IDS[r], SLOT_TIMES[startSlot + r]);
            for (int c = 0; c < 4; c++) {
                JSONObject item = grid[r][c];
                if (item == null) {
                    views.setInt(CELL_IDS[r][c], "setBackgroundResource", R.drawable.bg_widget_grid_empty);
                    views.setTextViewText(NAME_IDS[r][c], "");
                    views.setTextViewText(ROOM_IDS[r][c], "");
                    views.setViewVisibility(NAME_IDS[r][c], View.INVISIBLE);
                    views.setViewVisibility(ROOM_IDS[r][c], View.GONE);
                } else {
                    String name = item.optString("name", "").trim();
                    String room = item.optString("room", "").trim();
                    int colorIdx = (name.hashCode() & 0x7fffffff) % PALETTE_BG.length;
                    views.setInt(CELL_IDS[r][c], "setBackgroundResource", PALETTE_BG[colorIdx]);
                    views.setTextViewText(NAME_IDS[r][c], name);
                    views.setTextColor(NAME_IDS[r][c], paletteText[colorIdx]);
                    views.setViewVisibility(NAME_IDS[r][c], View.VISIBLE);
                    if (!room.isEmpty()) {
                        views.setTextViewText(ROOM_IDS[r][c], "@" + room);
                        views.setTextColor(ROOM_IDS[r][c], paletteText[colorIdx]);
                        views.setViewVisibility(ROOM_IDS[r][c], View.VISIBLE);
                    } else {
                        views.setTextViewText(ROOM_IDS[r][c], "");
                        views.setViewVisibility(ROOM_IDS[r][c], View.GONE);
                    }
                }
            }
        }

        // Launch app on root/header click.
        PendingIntent launchPi = CourseReminderReceiver.appIntent(context);
        views.setOnClickPendingIntent(R.id.widget_wg_root, launchPi);
        views.setOnClickPendingIntent(R.id.widget_wg_header, launchPi);

        // Bind bottom 4 navigation buttons.
        views.setOnClickPendingIntent(
            R.id.wg_btn_prev_day,
            navPendingIntent(context, appWidgetId, "prev_day", 1)
        );
        views.setOnClickPendingIntent(
            R.id.wg_btn_prev_slot,
            navPendingIntent(context, appWidgetId, "prev_slot", 2)
        );
        views.setOnClickPendingIntent(
            R.id.wg_btn_next_slot,
            navPendingIntent(context, appWidgetId, "next_slot", 3)
        );
        views.setOnClickPendingIntent(
            R.id.wg_btn_next_day,
            navPendingIntent(context, appWidgetId, "next_day", 4)
        );

        // Subtle visual feedback for active/boundary nav arrows.
        int dimColor = isNight ? 0x44FFFFFF : 0x5580868B;
        views.setInt(R.id.wg_btn_prev_day, "setColorFilter", dayPage == 0 ? dimColor : accentColor);
        views.setInt(R.id.wg_btn_next_day, "setColorFilter", dayPage == 1 ? dimColor : accentColor);
        views.setInt(R.id.wg_btn_prev_slot, "setColorFilter", slotPage == 0 ? dimColor : accentColor);
        views.setInt(R.id.wg_btn_next_slot, "setColorFilter", slotPage == 1 ? dimColor : accentColor);

        manager.updateAppWidget(appWidgetId, views);
    }

    private static PendingIntent navPendingIntent(
        Context context,
        int appWidgetId,
        String kind,
        int salt
    ) {
        Intent intent = new Intent(context, WeekGrid4x4WidgetProvider.class);
        intent.setAction(ACTION_NAVIGATE);
        intent.putExtra(EXTRA_WIDGET_ID, appWidgetId);
        intent.putExtra(EXTRA_NAV_KIND, kind);
        int requestCode = appWidgetId * 10 + salt;
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static int[] parseSlotRange(JSONObject item) {
        int startP = item.optInt("startPeriod", 0);
        int endP = item.optInt("endPeriod", 0);
        if (startP <= 0) {
            String period = item.optString("period", "");
            String digits = period.replaceAll("[^0-9\\-]", "");
            if (!digits.isEmpty()) {
                String[] parts = digits.split("-");
                try {
                    startP = Integer.parseInt(parts[0]);
                    endP = parts.length > 1 ? Integer.parseInt(parts[1]) : startP;
                } catch (Exception ignored) {}
            }
        }
        if (startP <= 0) startP = 1;
        if (endP < startP) endP = startP;
        return new int[] { periodToSlot(startP), periodToSlot(endP) };
    }

    private static int periodToSlot(int period) {
        if (period <= 2) return 0;
        if (period <= 4) return 1;
        if (period <= 6) return 2;
        if (period <= 9) return 3;
        if (period <= 11) return 4;
        return 5;
    }

    private static int todayDayIndex(Calendar cal) {
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        return dow == Calendar.SUNDAY ? 6 : (dow - Calendar.MONDAY);
    }

    private static String formatDateKey(Calendar cal) {
        return String.format(
            Locale.ROOT,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        );
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
