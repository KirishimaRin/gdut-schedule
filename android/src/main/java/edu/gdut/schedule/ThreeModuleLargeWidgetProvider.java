package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Build;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

public class ThreeModuleLargeWidgetProvider extends AppWidgetProvider {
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

    static void updateWidget(Context context, AppWidgetManager manager, int appWidgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_three_large);
        WidgetStyleHelper.applyWidgetBackground(
            context,
            views,
            R.id.widget_3l_root,
            R.id.widget_3l_bg_image,
            R.id.widget_3l_bg_scrim
        );
        WidgetStyleHelper.applyBottomFade(context, views, R.id.widget_3l_bottom_fade);
        JSONObject data = WidgetDataStore.loadWidgetData(context);

        String weekLabel = data.optString("weekLabel", "广工课表");
        JSONArray today = data.optJSONArray("todayCourses");
        if (today == null) today = data.optJSONArray("courses");
        JSONArray tomorrow = data.optJSONArray("tomorrowCourses");
        int todayCount = today != null ? today.length() : 0;
        int tomorrowCount = tomorrow != null ? tomorrow.length() : 0;
        int pendingCount = data.optInt("pendingCount", 0);

        views.setTextViewText(R.id.widget_3l_week, weekLabel);
        views.setTextViewText(
            R.id.widget_3l_summary,
            "今 " + todayCount + " · 明 " + tomorrowCount + " · 待 " + pendingCount
        );

        PendingIntent launchPi = CourseReminderReceiver.appIntent(context);
        views.setOnClickPendingIntent(R.id.widget_3l_root, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3l_header, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3l_today_empty, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3l_tomorrow_empty, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3l_ddl_empty, launchPi);
        WidgetStyleHelper.applyRowBackground(context, views, R.id.widget_3l_today_empty_bg);
        WidgetStyleHelper.applyRowBackground(context, views, R.id.widget_3l_tomorrow_empty_bg);
        WidgetStyleHelper.applyRowBackground(context, views, R.id.widget_3l_ddl_empty_bg);

        JSONArray tasks = data.optJSONArray("tasks");
        WidgetListService.bindCollection(
            context,
            views,
            appWidgetId,
            R.id.widget_3l_today_list,
            R.id.widget_3l_today_empty,
            WidgetListService.SECTION_TODAY,
            false,
            today,
            ThreeModuleCompactWidgetProvider.courseTemplatePendingIntent(context, appWidgetId, 3)
        );
        WidgetListService.bindCollection(
            context,
            views,
            appWidgetId,
            R.id.widget_3l_tomorrow_list,
            R.id.widget_3l_tomorrow_empty,
            WidgetListService.SECTION_TOMORROW,
            false,
            tomorrow,
            ThreeModuleCompactWidgetProvider.courseTemplatePendingIntent(context, appWidgetId, 4)
        );
        WidgetListService.bindCollection(
            context,
            views,
            appWidgetId,
            R.id.widget_3l_ddl_list,
            R.id.widget_3l_ddl_empty,
            WidgetListService.SECTION_TASKS,
            false,
            tasks,
            ThreeModuleCompactWidgetProvider.taskTemplatePendingIntent(
                context,
                appWidgetId,
                2
            )
        );

        manager.updateAppWidget(appWidgetId, views);
    }

    static void notifyDataChanged(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        if (Build.VERSION.SDK_INT >= 31) return;
        if (appWidgetIds == null || appWidgetIds.length == 0) return;
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_3l_today_list);
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_3l_tomorrow_list);
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_3l_ddl_list);
    }
}
