package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

public class ThreeModuleCompactWidgetProvider extends AppWidgetProvider {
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
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_three_compact);
        WidgetStyleHelper.applyWidgetBackground(
            context,
            views,
            R.id.widget_3c_root,
            R.id.widget_3c_bg_image,
            R.id.widget_3c_bg_scrim
        );
        WidgetStyleHelper.applyBottomFade(context, views, R.id.widget_3c_bottom_fade);
        JSONObject data = WidgetDataStore.loadWidgetData(context);

        String weekLabel = data.optString("weekLabel", "广工课表");
        JSONArray today = data.optJSONArray("todayCourses");
        if (today == null) today = data.optJSONArray("courses");
        JSONArray tomorrow = data.optJSONArray("tomorrowCourses");
        int todayCount = today != null ? today.length() : 0;
        int tomorrowCount = tomorrow != null ? tomorrow.length() : 0;
        int pendingCount = data.optInt("pendingCount", 0);

        views.setTextViewText(R.id.widget_3c_week, weekLabel);
        views.setTextViewText(
            R.id.widget_3c_summary,
            "今 " + todayCount + " · 明 " + tomorrowCount + " · 待 " + pendingCount
        );

        PendingIntent launchPi = CourseReminderReceiver.appIntent(context);
        views.setOnClickPendingIntent(R.id.widget_3c_root, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3c_header, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3c_today_empty, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3c_tomorrow_empty, launchPi);
        views.setOnClickPendingIntent(R.id.widget_3c_ddl_empty, launchPi);
        WidgetStyleHelper.applyRowBackground(context, views, R.id.widget_3c_today_empty_bg);
        WidgetStyleHelper.applyRowBackground(context, views, R.id.widget_3c_tomorrow_empty_bg);
        WidgetStyleHelper.applyRowBackground(context, views, R.id.widget_3c_ddl_empty_bg);

        JSONArray tasks = data.optJSONArray("tasks");
        WidgetListService.bindCollection(
            context,
            views,
            appWidgetId,
            R.id.widget_3c_today_list,
            R.id.widget_3c_today_empty,
            WidgetListService.SECTION_TODAY,
            true,
            today,
            courseTemplatePendingIntent(context, appWidgetId, 1)
        );
        WidgetListService.bindCollection(
            context,
            views,
            appWidgetId,
            R.id.widget_3c_tomorrow_list,
            R.id.widget_3c_tomorrow_empty,
            WidgetListService.SECTION_TOMORROW,
            true,
            tomorrow,
            courseTemplatePendingIntent(context, appWidgetId, 2)
        );
        WidgetListService.bindCollection(
            context,
            views,
            appWidgetId,
            R.id.widget_3c_ddl_list,
            R.id.widget_3c_ddl_empty,
            WidgetListService.SECTION_TASKS,
            true,
            tasks,
            taskTemplatePendingIntent(context, appWidgetId, 1)
        );

        manager.updateAppWidget(appWidgetId, views);
    }

    static void notifyDataChanged(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        if (Build.VERSION.SDK_INT >= 31) return;
        if (appWidgetIds == null || appWidgetIds.length == 0) return;
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_3c_today_list);
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_3c_tomorrow_list);
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_3c_ddl_list);
    }

    static PendingIntent courseTemplatePendingIntent(Context context, int appWidgetId, int slot) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        return PendingIntent.getActivity(
            context,
            61000 + (appWidgetId * 10) + slot,
            intent,
            flags
        );
    }

    static PendingIntent taskTemplatePendingIntent(
        Context context,
        int appWidgetId,
        int slot
    ) {
        Intent intent = new Intent(context, CourseReminderReceiver.class);
        intent.setAction(CourseReminderReceiver.ACTION_COMPLETE_TASK);
        intent.putExtra(CourseReminderReceiver.EXTRA_NOTIFICATION_ID, 0);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 31) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        return PendingIntent.getBroadcast(
            context,
            62000 + (appWidgetId * 10) + slot,
            intent,
            flags
        );
    }
}
