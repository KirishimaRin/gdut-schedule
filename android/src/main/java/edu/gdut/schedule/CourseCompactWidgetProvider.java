package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

public class CourseCompactWidgetProvider extends AppWidgetProvider {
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
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_course_compact);
        WidgetStyleHelper.applyWidgetBackground(
            context,
            views,
            R.id.widget_course_compact_root,
            R.id.widget_course_compact_bg_image,
            R.id.widget_course_compact_bg_scrim
        );
        JSONObject data = WidgetDataStore.loadWidgetData(context);

        String courseHeader = data.optString("courseHeader", "今日课程");
        views.setTextViewText(R.id.widget_course_compact_header, courseHeader);

        PendingIntent launchPi = CourseReminderReceiver.appIntent(context);
        views.setOnClickPendingIntent(R.id.widget_course_compact_root, launchPi);

        int[] rowIds = {
            R.id.widget_course_compact_row_0,
            R.id.widget_course_compact_row_1
        };
        int[] nameIds = {
            R.id.widget_course_compact_name_0,
            R.id.widget_course_compact_name_1
        };
        int[] metaIds = {
            R.id.widget_course_compact_meta_0,
            R.id.widget_course_compact_meta_1
        };
        JSONArray courses = data.optJSONArray("courses");
        int courseCount = courses != null ? Math.min(2, courses.length()) : 0;
        views.setViewVisibility(R.id.widget_course_compact_empty, courseCount == 0 ? View.VISIBLE : View.GONE);
        WidgetStyleHelper.applyStaticRowOpacity(context, views, R.id.widget_course_compact_empty);

        for (int i = 0; i < 2; i++) {
            if (i < courseCount) {
                JSONObject c = courses.optJSONObject(i);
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

        manager.updateAppWidget(appWidgetId, views);
    }
}
