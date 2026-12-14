package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

public class TodoCompactWidgetProvider extends AppWidgetProvider {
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
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_todo_compact);
        WidgetStyleHelper.applyWidgetBackground(
            context,
            views,
            R.id.widget_todo_compact_root,
            R.id.widget_todo_compact_bg_image,
            R.id.widget_todo_compact_bg_scrim
        );
        JSONObject data = WidgetDataStore.loadWidgetData(context);

        int pendingCount = data.optInt("pendingCount", 0);
        views.setTextViewText(R.id.widget_todo_compact_heading, pendingCount + " 项待办");

        PendingIntent launchPi = CourseReminderReceiver.appIntent(context);
        views.setOnClickPendingIntent(R.id.widget_todo_compact_root, launchPi);
        views.setOnClickPendingIntent(R.id.widget_todo_compact_header, launchPi);
        views.setOnClickPendingIntent(R.id.widget_todo_compact_empty, launchPi);

        int[] rowIds = {
            R.id.widget_todo_compact_row_0,
            R.id.widget_todo_compact_row_1,
            R.id.widget_todo_compact_row_2
        };
        int[] titleIds = {
            R.id.widget_todo_compact_title_0,
            R.id.widget_todo_compact_title_1,
            R.id.widget_todo_compact_title_2
        };
        JSONArray tasks = data.optJSONArray("tasks");
        int taskCount = tasks != null ? Math.min(3, tasks.length()) : 0;
        views.setViewVisibility(R.id.widget_todo_compact_empty, taskCount == 0 ? View.VISIBLE : View.GONE);
        WidgetStyleHelper.applyStaticRowOpacity(context, views, R.id.widget_todo_compact_empty);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;

        for (int i = 0; i < 3; i++) {
            if (i < taskCount) {
                JSONObject t = tasks.optJSONObject(i);
                String taskId = t != null ? t.optString("id", "") : "";
                String title = t != null ? t.optString("title", "") : "";
                views.setViewVisibility(rowIds[i], View.VISIBLE);
                views.setTextViewText(titleIds[i], title);
                WidgetStyleHelper.applyStaticRowOpacity(context, views, rowIds[i]);

                Intent complete = new Intent(context, CourseReminderReceiver.class);
                complete.setAction(CourseReminderReceiver.ACTION_COMPLETE_TASK);
                complete.putExtra(CourseReminderReceiver.EXTRA_TASK_ID, taskId);
                complete.putExtra(CourseReminderReceiver.EXTRA_NOTIFICATION_ID, 0);
                PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    ("todo2x2-done-" + taskId + "-" + i).hashCode() & 0x7fffffff,
                    complete,
                    flags
                );
                views.setOnClickPendingIntent(rowIds[i], pi);
            } else {
                views.setViewVisibility(rowIds[i], View.GONE);
            }
        }

        manager.updateAppWidget(appWidgetId, views);
    }
}
