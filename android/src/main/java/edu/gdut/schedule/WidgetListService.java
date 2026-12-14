package edu.gdut.schedule;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class WidgetListService extends RemoteViewsService {
    static final String EXTRA_SECTION = "edu.gdut.schedule.WIDGET_SECTION";
    static final String EXTRA_COMPACT = "edu.gdut.schedule.WIDGET_COMPACT";
    static final String SECTION_TODAY = "today";
    static final String SECTION_TOMORROW = "tomorrow";
    static final String SECTION_TASKS = "tasks";
    static final String SECTION_DAILY_TODAY = "daily_today";
    static final String SECTION_DAILY_TOMORROW = "daily_tomorrow";
    private static final int[] DAILY_BAR_DRAWABLES = {
        R.drawable.bg_widget_bar_blue,
        R.drawable.bg_widget_bar_teal,
        R.drawable.bg_widget_bar_green,
        R.drawable.bg_widget_bar_orange,
        R.drawable.bg_widget_bar_purple,
    };

    static void bindCollection(
        Context context,
        RemoteViews views,
        int appWidgetId,
        int listId,
        int emptyId,
        String section,
        boolean compact,
        JSONArray items,
        PendingIntent templatePi
    ) {
        if (Build.VERSION.SDK_INT >= 31) {
            Api31Collections.bind(context, views, listId, section, compact, items);
        } else {
            Intent serviceIntent = new Intent(context, WidgetListService.class);
            serviceIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
            serviceIntent.putExtra(EXTRA_SECTION, section);
            serviceIntent.putExtra(EXTRA_COMPACT, compact);
            serviceIntent.setData(
                Uri.parse(
                    "gdutwidget://list/"
                        + appWidgetId
                        + "/"
                        + section
                        + "/"
                        + (compact ? "compact" : "large")
                )
            );
            views.setRemoteAdapter(listId, serviceIntent);
        }
        views.setEmptyView(listId, emptyId);
        views.setPendingIntentTemplate(listId, templatePi);
    }

    static RemoteViews buildRowView(
        Context context,
        String section,
        boolean compact,
        JSONObject item
    ) {
        if (SECTION_TASKS.equals(section)) {
            int layoutId = compact
                ? R.layout.widget_item_task_compact
                : R.layout.widget_item_task_large;
            RemoteViews rv = new RemoteViews(context.getPackageName(), layoutId);
            String taskId = item.optString("id", "");
            String title = item.optString("title", "");
            String badge = item.optString("badge", "");
            String level = item.optString("level", "");
            rv.setTextViewText(R.id.widget_item_title, title);
            rv.setTextViewText(R.id.widget_item_badge, badge);

            int badgeColor;
            if ("overdue".equals(level) || "urgent".equals(level)) {
                badgeColor = context.getColor(R.color.widget_danger);
            } else if ("soon".equals(level)) {
                badgeColor = context.getColor(R.color.widget_warn);
            } else {
                badgeColor = context.getColor(R.color.widget_accent);
            }
            rv.setTextColor(R.id.widget_item_badge, badgeColor);
            WidgetStyleHelper.applyRowBackground(context, rv, R.id.widget_item_bg);

            Intent fillIn = new Intent();
            fillIn.putExtra(CourseReminderReceiver.EXTRA_TASK_ID, taskId);
            rv.setOnClickFillInIntent(R.id.widget_item_root, fillIn);
            return rv;
        }

        if (SECTION_DAILY_TODAY.equals(section) || SECTION_DAILY_TOMORROW.equals(section)) {
            RemoteViews rv = new RemoteViews(
                context.getPackageName(),
                R.layout.widget_item_daily_4x4
            );
            String name = item.optString("name", "").trim();
            String period = item.optString("period", "").trim();
            String room = item.optString("room", "").trim();
            String teacher = item.optString("teacher", "").trim();
            String startTime = item.optString("startTime", "").trim();
            String endTime = item.optString("endTime", "").trim();
            if (startTime.isEmpty()) startTime = fallbackClock(item.optInt("startPeriod", 1), true);
            if (endTime.isEmpty()) endTime = fallbackClock(item.optInt("endPeriod", item.optInt("startPeriod", 1)), false);

            StringBuilder sub = new StringBuilder();
            if (!period.isEmpty()) sub.append("第").append(period);
            if (!room.isEmpty()) {
                if (sub.length() > 0) sub.append(" | ");
                sub.append(room);
            }
            if (!teacher.isEmpty()) {
                if (sub.length() > 0) sub.append(" | ");
                sub.append(teacher);
            }

            rv.setTextViewText(R.id.widget_daily_item_start, startTime);
            rv.setTextViewText(R.id.widget_daily_item_end, endTime);
            rv.setTextViewText(R.id.widget_item_title, name);
            rv.setTextViewText(R.id.widget_item_sub, sub.toString());
            int barIdx = (name.hashCode() & 0x7fffffff) % DAILY_BAR_DRAWABLES.length;
            rv.setImageViewResource(R.id.widget_daily_item_bar, DAILY_BAR_DRAWABLES[barIdx]);
            WidgetStyleHelper.applyRowBackground(context, rv, R.id.widget_item_bg);
            rv.setOnClickFillInIntent(R.id.widget_item_root, new Intent());
            return rv;
        }

        int layoutId = compact
            ? R.layout.widget_item_course_compact
            : R.layout.widget_item_course_large;
        RemoteViews rv = new RemoteViews(context.getPackageName(), layoutId);
        String name = item.optString("name", "");
        String period = item.optString("period", "");
        String room = item.optString("room", "");
        String sub = room.isEmpty() ? period : (period + " · " + room);
        rv.setTextViewText(R.id.widget_item_title, name);
        rv.setTextViewText(R.id.widget_item_sub, sub);
        WidgetStyleHelper.applyRowBackground(context, rv, R.id.widget_item_bg);
        rv.setOnClickFillInIntent(R.id.widget_item_root, new Intent());
        return rv;
    }

    static long computeItemId(JSONObject item, int position) {
        if (item == null) return position;
        String key =
            item.optString("id", "")
                + "|"
                + item.optString("name", "")
                + "|"
                + item.optString("title", "")
                + "|"
                + item.optString("period", "")
                + "|"
                + item.optString("room", "")
                + "|"
                + item.optString("due", "")
                + "|"
                + item.optString("badge", "")
                + "|"
                + position;
        return ((long) key.hashCode() << 32) ^ (position & 0xffffffffL);
    }

    private static final class Api31Collections {
        static void bind(
            Context context,
            RemoteViews views,
            int listId,
            String section,
            boolean compact,
            JSONArray items
        ) {
            RemoteViews.RemoteCollectionItems.Builder builder =
                new RemoteViews.RemoteCollectionItems.Builder();
            builder.setHasStableIds(true);
            builder.setViewTypeCount(1);
            if (items != null) {
                int count = Math.min(items.length(), 24);
                for (int i = 0; i < count; i++) {
                    JSONObject item = items.optJSONObject(i);
                    if (item == null) continue;
                    builder.addItem(
                        computeItemId(item, i),
                        buildRowView(context, section, compact, item)
                    );
                }
            }
            views.setRemoteAdapter(listId, builder.build());
        }
    }

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        String section = intent != null ? intent.getStringExtra(EXTRA_SECTION) : SECTION_TODAY;
        if (section == null || section.isEmpty()) section = SECTION_TODAY;
        boolean compact = intent == null || intent.getBooleanExtra(EXTRA_COMPACT, true);
        return new WidgetListFactory(getApplicationContext(), section, compact);
    }

    private static final class WidgetListFactory implements RemoteViewsFactory {
        private final Context context;
        private final String section;
        private final boolean compact;
        private final Object lock = new Object();
        private final List<JSONObject> items = new ArrayList<>();

        WidgetListFactory(Context context, String section, boolean compact) {
            this.context = context;
            this.section = section;
            this.compact = compact;
        }

        @Override
        public void onCreate() {
            onDataSetChanged();
        }

        @Override
        public void onDataSetChanged() {
            JSONObject data = WidgetDataStore.loadWidgetData(context);
            JSONArray source = null;
            if (SECTION_TASKS.equals(section)) {
                source = data.optJSONArray("tasks");
            } else if (SECTION_TOMORROW.equals(section) || SECTION_DAILY_TOMORROW.equals(section)) {
                source = data.optJSONArray("tomorrowCourses");
            } else {
                source = data.optJSONArray("todayCourses");
                if (source == null) source = data.optJSONArray("courses");
            }
            List<JSONObject> next = new ArrayList<>();
            if (source != null) {
                for (int i = 0; i < source.length(); i++) {
                    JSONObject item = source.optJSONObject(i);
                    if (item != null) next.add(item);
                }
            }
            synchronized (lock) {
                items.clear();
                items.addAll(next);
            }
        }

        @Override
        public void onDestroy() {
            synchronized (lock) {
                items.clear();
            }
        }

        @Override
        public int getCount() {
            synchronized (lock) {
                return items.size();
            }
        }

        @Override
        public RemoteViews getViewAt(int position) {
            JSONObject item;
            synchronized (lock) {
                if (position < 0 || position >= items.size()) return null;
                item = items.get(position);
            }
            return buildRowView(context, section, compact, item);
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public long getItemId(int position) {
            JSONObject item;
            synchronized (lock) {
                if (position < 0 || position >= items.size()) return position;
                item = items.get(position);
            }
            return computeItemId(item, position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }
    }

    private static String fallbackClock(int period, boolean start) {
        String[][] clocks = {
            { "08:30", "09:15" },
            { "09:20", "10:05" },
            { "10:25", "11:10" },
            { "11:15", "12:00" },
            { "13:50", "14:35" },
            { "14:40", "15:25" },
            { "15:30", "16:15" },
            { "16:30", "17:15" },
            { "17:20", "18:05" },
            { "18:30", "19:15" },
            { "19:20", "20:05" },
            { "20:10", "20:55" },
        };
        int idx = Math.max(0, Math.min(clocks.length - 1, period - 1));
        return start ? clocks[idx][0] : clocks[idx][1];
    }
}
