package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

public class TodayTomorrowWidgetProvider extends AppWidgetProvider {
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

    static void updateWidget(Context context, AppWidgetManager manager, int appWidgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_today_tomorrow);
        WidgetStyleHelper.applyWidgetBackground(
            context,
            views,
            R.id.widget_tt_root,
            R.id.widget_tt_bg_image,
            R.id.widget_tt_bg_scrim
        );
        JSONObject data = WidgetDataStore.loadWidgetData(context);

        String weekLabel = data.optString("weekLabel", "广工课表");
        JSONArray today = data.optJSONArray("todayCourses");
        if (today == null) today = data.optJSONArray("courses");
        JSONArray tomorrow = data.optJSONArray("tomorrowCourses");

        int todayTotal = today != null ? today.length() : 0;
        int tomorrowTotal = tomorrow != null ? tomorrow.length() : 0;

        views.setTextViewText(R.id.widget_tt_week, weekLabel);
        views.setTextViewText(
            R.id.widget_tt_summary,
            "今 " + todayTotal + " 门 · 明 " + tomorrowTotal + " 门"
        );

        PendingIntent launchPi = CourseReminderReceiver.appIntent(context);
        views.setOnClickPendingIntent(R.id.widget_tt_root, launchPi);

        bindColumn(
            context,
            views,
            today,
            R.id.widget_tt_today_empty,
            new int[] { R.id.widget_tt_today_row_0, R.id.widget_tt_today_row_1, R.id.widget_tt_today_row_2 },
            new int[] { R.id.widget_tt_today_name_0, R.id.widget_tt_today_name_1, R.id.widget_tt_today_name_2 },
            new int[] { R.id.widget_tt_today_meta_0, R.id.widget_tt_today_meta_1, R.id.widget_tt_today_meta_2 }
        );

        bindColumn(
            context,
            views,
            tomorrow,
            R.id.widget_tt_tomorrow_empty,
            new int[] { R.id.widget_tt_tomorrow_row_0, R.id.widget_tt_tomorrow_row_1, R.id.widget_tt_tomorrow_row_2 },
            new int[] { R.id.widget_tt_tomorrow_name_0, R.id.widget_tt_tomorrow_name_1, R.id.widget_tt_tomorrow_name_2 },
            new int[] { R.id.widget_tt_tomorrow_meta_0, R.id.widget_tt_tomorrow_meta_1, R.id.widget_tt_tomorrow_meta_2 }
        );

        manager.updateAppWidget(appWidgetId, views);
    }

    private static void bindColumn(
        Context context,
        RemoteViews views,
        JSONArray list,
        int emptyId,
        int[] rowIds,
        int[] nameIds,
        int[] metaIds
    ) {
        int count = list != null ? Math.min(3, list.length()) : 0;
        views.setViewVisibility(emptyId, count == 0 ? View.VISIBLE : View.GONE);
        WidgetStyleHelper.applyStaticRowOpacity(context, views, emptyId);
        for (int i = 0; i < 3; i++) {
            if (i < count) {
                JSONObject c = list.optJSONObject(i);
                String name = c != null ? c.optString("name", "") : "";
                String period = c != null ? c.optString("period", "") : "";
                String room = c != null ? c.optString("room", "") : "";
                String meta = room.isEmpty() ? period : (period + " · " + room);
                views.setViewVisibility(rowIds[i], View.VISIBLE);
                views.setTextViewText(nameIds[i], name);
                views.setTextViewText(metaIds[i], meta);
                WidgetStyleHelper.applyStaticRowOpacity(context, views, rowIds[i]);
            } else {
                views.setViewVisibility(rowIds[i], View.GONE);
            }
        }
    }
}
