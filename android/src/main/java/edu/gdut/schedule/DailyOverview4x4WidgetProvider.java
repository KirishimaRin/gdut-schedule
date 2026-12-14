package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * 4x4 Daily Overview home-screen widget showing clean large course cards with
 * start/end clocks, color accent bars, period/room/teacher metadata, scrollable
 * overflow via Android 12+ RemoteCollectionItems, and Today/Tomorrow toggle.
 */
public class DailyOverview4x4WidgetProvider extends AppWidgetProvider {
    static final String ACTION_SWITCH_DAY = "edu.gdut.schedule.DAILY_4X4_SWITCH";
    private static final String EXTRA_WIDGET_ID = "widget_id";
    private static final String EXTRA_DAY_MODE = "day_mode";
    private static final String PREFS = "gdut_widget_4x4_state";
    private static final String[] WEEKDAY_NAMES = {
        "", "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"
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
        notifyDataChanged(context, manager, appWidgetIds);
        WidgetDataStore.recordWidgetRendered(context);
        FocusScheduler.scheduleNextMidnightWidgetRefresh(context);
    }

    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        super.onDeleted(context, appWidgetIds);
        if (context == null || appWidgetIds == null) return;
        SharedPreferences.Editor editor = prefs(context).edit();
        for (int id : appWidgetIds) {
            editor.remove("daily_mode_" + id).remove("daily_date_" + id);
        }
        editor.apply();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (context == null || intent == null) return;
        if (!ACTION_SWITCH_DAY.equals(intent.getAction())) return;
        int widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        int mode = intent.getIntExtra(EXTRA_DAY_MODE, 0);
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return;
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (!isOwnedWidgetId(context, manager, widgetId)) return;

        String todayKey = formatDateKey(Calendar.getInstance());
        prefs(context)
            .edit()
            .putInt("daily_mode_" + widgetId, mode == 1 ? 1 : 0)
            .putString("daily_date_" + widgetId, todayKey)
            .apply();

        if (manager != null) {
            updateWidget(context, manager, widgetId);
            notifyDataChanged(context, manager, new int[] { widgetId });
        }
    }

    private static boolean isOwnedWidgetId(Context context, AppWidgetManager manager, int widgetId) {
        if (manager == null) return false;
        int[] ids = manager.getAppWidgetIds(new android.content.ComponentName(context, DailyOverview4x4WidgetProvider.class));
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
        RemoteViews views = new RemoteViews(
            context.getPackageName(),
            R.layout.widget_daily_overview_4x4
        );
        WidgetStyleHelper.applyWidgetBackground(
            context,
            views,
            R.id.widget_daily_4x4_root,
            R.id.widget_daily_4x4_bg_image,
            R.id.widget_daily_4x4_bg_scrim
        );

        JSONObject data = WidgetDataStore.loadWidgetData(context);
        Calendar now = Calendar.getInstance();
        String todayKey = formatDateKey(now);
        SharedPreferences p = prefs(context);
        int mode = todayKey.equals(p.getString("daily_date_" + appWidgetId, ""))
            ? p.getInt("daily_mode_" + appWidgetId, 0)
            : 0;
        boolean showTomorrow = mode == 1;

        Calendar targetCal = (Calendar) now.clone();
        if (showTomorrow) targetCal.add(Calendar.DAY_OF_MONTH, 1);
        String weekday = WEEKDAY_NAMES[targetCal.get(Calendar.DAY_OF_WEEK)];

        views.setTextViewText(
            R.id.widget_daily_4x4_title,
            (showTomorrow ? "明天 / " : "今天 / ") + weekday
        );
        String weekLabel = showTomorrow
            ? data.optString("tomorrowWeekLabel", data.optString("weekLabel", "广工课表"))
            : data.optString("weekLabel", "广工课表");
        views.setTextViewText(R.id.widget_daily_4x4_week, weekLabel);

        JSONArray courses = showTomorrow
            ? data.optJSONArray("tomorrowCourses")
            : data.optJSONArray("todayCourses");
        if (!showTomorrow && courses == null) {
            courses = data.optJSONArray("courses");
        }
        int count = courses != null ? courses.length() : 0;

        views.setTextViewText(
            R.id.widget_daily_4x4_empty_text,
            showTomorrow ? "明日无课 · 好好安排" : "今日无课 · 好好休息"
        );
        String footer;
        if (count == 0) {
            footer = showTomorrow ? "明日暂无课程" : "今日暂无课程";
        } else if (count > 4) {
            footer = "共 " + count + " 节课程 · 可下滑查看全部";
        } else {
            footer = "共 " + count + " 节课程";
        }
        views.setTextViewText(R.id.widget_daily_4x4_footer, footer);

        int white = 0xFFFFFFFF;
        int secondary = context.getColor(R.color.widget_text_secondary);
        views.setInt(
            R.id.widget_daily_4x4_btn_today,
            "setBackgroundResource",
            showTomorrow ? R.drawable.bg_widget_pill_idle : R.drawable.bg_widget_pill_active
        );
        views.setTextColor(R.id.widget_daily_4x4_btn_today, showTomorrow ? secondary : white);
        views.setInt(
            R.id.widget_daily_4x4_btn_tomorrow,
            "setBackgroundResource",
            showTomorrow ? R.drawable.bg_widget_pill_active : R.drawable.bg_widget_pill_idle
        );
        views.setTextColor(R.id.widget_daily_4x4_btn_tomorrow, showTomorrow ? white : secondary);

        PendingIntent launchPi = CourseReminderReceiver.appIntent(context);
        views.setOnClickPendingIntent(R.id.widget_daily_4x4_root, launchPi);
        views.setOnClickPendingIntent(R.id.widget_daily_4x4_header, launchPi);
        views.setOnClickPendingIntent(R.id.widget_daily_4x4_empty, launchPi);

        views.setOnClickPendingIntent(
            R.id.widget_daily_4x4_btn_today,
            switchPendingIntent(context, appWidgetId, 0)
        );
        views.setOnClickPendingIntent(
            R.id.widget_daily_4x4_btn_tomorrow,
            switchPendingIntent(context, appWidgetId, 1)
        );

        WidgetListService.bindCollection(
            context,
            views,
            appWidgetId,
            R.id.widget_daily_4x4_list,
            R.id.widget_daily_4x4_empty,
            showTomorrow
                ? WidgetListService.SECTION_DAILY_TOMORROW
                : WidgetListService.SECTION_DAILY_TODAY,
            false,
            courses,
            ThreeModuleCompactWidgetProvider.courseTemplatePendingIntent(context, appWidgetId, 6)
        );

        manager.updateAppWidget(appWidgetId, views);
    }

    static void notifyDataChanged(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        if (Build.VERSION.SDK_INT >= 31) return;
        if (appWidgetIds == null || appWidgetIds.length == 0) return;
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_daily_4x4_list);
    }

    private static PendingIntent switchPendingIntent(Context context, int appWidgetId, int mode) {
        Intent intent = new Intent(context, DailyOverview4x4WidgetProvider.class);
        intent.setAction(ACTION_SWITCH_DAY);
        intent.putExtra(EXTRA_WIDGET_ID, appWidgetId);
        intent.putExtra(EXTRA_DAY_MODE, mode);
        int requestCode = appWidgetId * 10 + 7 + mode;
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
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
