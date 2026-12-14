package edu.gdut.schedule;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Syncs upcoming courses, exams, and pending DDL tasks into a user-selected
 * Android system calendar via standard CalendarContract APIs.
 *
 * Reliability & safety guarantees:
 * - Incremental diff sync (keyed by event fingerprint + target calendar ID):
 *   unchanged courses/exams are NEVER deleted or recreated when a DDL changes.
 * - New events are inserted BEFORE obsolete events are deleted so an unexpected
 *   process kill mid-sync never wipes the user's semester schedule.
 * - All mutations run under SYNC_LOCK to prevent concurrent duplicate writes.
 * - Deletions require our ownership signature in DESCRIPTION so unrelated personal
 *   events can never be deleted even if a calendar provider recycles IDs.
 */
final class CalendarSyncHelper {
    private static final Object SYNC_LOCK = new Object();
    private static final String PREFS = "gdut_calendar_sync_v1";
    private static final String KEY_EVENT_IDS = "event_ids";
    private static final String KEY_EVENT_KEY_MAP = "event_key_map";
    private static final String KEY_TASK_EVENT_MAP = "task_event_map";
    private static final String KEY_TARGET_CAL_ID = "target_calendar_id";
    private static final String KEY_TARGET_CAL_NAME = "target_calendar_name";
    private static final String KEY_COURSE_COUNT = "synced_course_count";
    private static final String KEY_EXAM_COUNT = "synced_exam_count";
    private static final String KEY_TASK_COUNT = "synced_task_count";
    private static final String KEY_LAST_SYNC_AT = "last_sync_at";
    private static final String KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled";
    private static final String KEY_LAST_PAYLOAD_HASH = "last_payload_hash";
    private static final int MAX_SYNC_EVENTS = 1500;
    private static final int MAX_REMINDER_MINUTES = 14 * 24 * 60; // 14 days
    private static final String SYNC_SIGNATURE = "由「广工课表」同步";
    private static final String OWNED_EVENT_SELECTION =
        CalendarContract.Events.DESCRIPTION + " LIKE ?";
    private static final String[] OWNED_EVENT_ARGS =
        new String[] { "%" + SYNC_SIGNATURE + "%" };

    private CalendarSyncHelper() {}

    static final class CalendarInfo {
        final long id;
        final String displayName;
        final String accountName;
        final String accountType;
        final boolean primary;
        final boolean visible;
        final int rank;

        CalendarInfo(
            long id,
            String displayName,
            String accountName,
            String accountType,
            boolean primary,
            boolean visible,
            int rank
        ) {
            this.id = id;
            this.displayName = displayName;
            this.accountName = accountName;
            this.accountType = accountType;
            this.primary = primary;
            this.visible = visible;
            this.rank = rank;
        }
    }

    static boolean hasPermissions(Context context) {
        if (context == null) return false;
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR)
            == PackageManager.PERMISSION_GRANTED
            && context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR)
            == PackageManager.PERMISSION_GRANTED;
    }

    static boolean isAutoSyncEnabled(Context context) {
        if (context == null) return false;
        return prefs(context).getBoolean(KEY_AUTO_SYNC_ENABLED, false);
    }

    static JSONObject getStatus(Context context) {
        synchronized (SYNC_LOCK) {
            return buildStatusLocked(context);
        }
    }

    private static JSONObject buildStatusLocked(Context context) {
        JSONObject out = new JSONObject();
        SharedPreferences prefs = prefs(context);
        boolean granted = hasPermissions(context);
        List<Long> trackedIds = loadTrackedEventIds(prefs);
        long savedCalId = prefs.getLong(KEY_TARGET_CAL_ID, -1L);
        String savedCalName = prefs.getString(KEY_TARGET_CAL_NAME, "");
        int courseCount = prefs.getInt(KEY_COURSE_COUNT, 0);
        int examCount = prefs.getInt(KEY_EXAM_COUNT, 0);
        int taskCount = prefs.getInt(KEY_TASK_COUNT, 0);
        long lastSyncAt = prefs.getLong(KEY_LAST_SYNC_AT, 0L);
        boolean autoEnabled = prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, false);

        List<CalendarInfo> calendars = granted
            ? listWritableCalendars(context)
            : Collections.emptyList();
        CalendarInfo activeCal = resolveTargetCalendar(calendars, savedCalId);

        try {
            out.put("ok", true);
            out.put("action", "status");
            out.put("hasPermission", granted);
            out.put("autoSyncEnabled", autoEnabled);
            out.put("calendars", calendarsToJson(calendars));
            if (activeCal != null) {
                out.put("targetCalendarId", activeCal.id);
                out.put("targetCalendarName", activeCal.displayName);
            } else {
                out.put("targetCalendarId", savedCalId > 0 ? savedCalId : -1L);
                out.put("targetCalendarName", savedCalName);
            }
            out.put("syncedCourseCount", courseCount);
            out.put("syncedExamCount", examCount);
            out.put("syncedTaskCount", taskCount);
            out.put("syncedTotal", trackedIds.size());
            out.put("lastSyncAt", lastSyncAt);
        } catch (Exception ignored) {}
        return out;
    }

    static JSONObject syncEvents(Context context, String payloadJson) {
        return syncEvents(context, payloadJson, false);
    }

    static JSONObject syncEvents(Context context, String payloadJson, boolean autoMode) {
        synchronized (SYNC_LOCK) {
            String action = autoMode ? "auto-sync" : "sync";
            JSONObject out = new JSONObject();
            SharedPreferences prefs = prefs(context);

            if (autoMode && !prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, false)) {
                out = buildStatusLocked(context);
                try {
                    out.put("action", action);
                    out.put("skipped", true);
                } catch (Exception ignored) {}
                return out;
            }

            if (!hasPermissions(context)) {
                try {
                    out.put("ok", false);
                    out.put("action", action);
                    out.put("hasPermission", false);
                    out.put("permissionDenied", !autoMode);
                    out.put("skipped", autoMode);
                    if (!autoMode) {
                        out.put("error", "未授予系统日历权限，无法写入日程。");
                    }
                } catch (Exception ignored) {}
                return out;
            }

            try {
                String normalizedPayload =
                    payloadJson == null || payloadJson.trim().isEmpty() ? "{}" : payloadJson;
                JSONObject payload = new JSONObject(normalizedPayload);
                long requestedCalId = payload.optLong("calendarId", -1L);
                JSONArray rawEvents = payload.optJSONArray("events");
                int eventLength = rawEvents == null ? 0 : rawEvents.length();

                List<CalendarInfo> calendars = listWritableCalendars(context);
                long preferredCalId = requestedCalId > 0
                    ? requestedCalId
                    : prefs.getLong(KEY_TARGET_CAL_ID, -1L);
                CalendarInfo target = resolveTargetCalendar(calendars, preferredCalId);
                if (target == null) {
                    out = buildStatusLocked(context);
                    out.put("ok", false);
                    out.put("action", action);
                    if (!autoMode) {
                        out.put(
                            "error",
                            "未找到可写入的系统日历，请先打开一次手机自带的「日历」App 后再试。"
                        );
                    }
                    return out;
                }

                String payloadHash = sha256(target.id + "|" + normalizedPayload);
                if (autoMode && payloadHash.equals(prefs.getString(KEY_LAST_PAYLOAD_HASH, ""))) {
                    out = buildStatusLocked(context);
                    out.put("action", action);
                    out.put("skipped", true);
                    return out;
                }

                if (eventLength == 0) {
                    deleteTrackedEvents(context, prefs);
                    long now = System.currentTimeMillis();
                    saveSyncState(
                        prefs,
                        Collections.emptyList(),
                        new JSONObject(),
                        new JSONObject(),
                        target.id,
                        target.displayName,
                        0,
                        0,
                        0,
                        now,
                        autoMode ? prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, false) : false,
                        payloadHash
                    );
                    out = buildStatusLocked(context);
                    out.put("action", action);
                    if (autoMode) {
                        out.put("ok", true);
                        out.put("expectedCount", 0);
                        out.put("writtenCount", 0);
                    } else {
                        out.put("ok", false);
                        out.put("error", "当前没有可同步的剩余课程、考试或待办 DDL。");
                    }
                    return out;
                }

                // Load existing fingerprint -> eventId map (and recover any orphaned events owned by this app).
                Map<String, Long> existingKeyMap = loadEventKeyMap(prefs);
                Set<Long> previousAllIds = new LinkedHashSet<>(loadTrackedEventIds(prefs));
                ContentResolver resolver = context.getContentResolver();
                String tz = TimeZone.getDefault().getID();
                Map<String, java.util.ArrayDeque<Long>> discoveredOwnedByContent = new HashMap<>();
                Set<Long> discoveredEventIds = new java.util.HashSet<>();
                for (OwnedEventRow row : findOwnedEventsInCalendar(resolver, target.id)) {
                    previousAllIds.add(row.id);
                    discoveredEventIds.add(row.id);
                    String contentKey = buildOwnedContentKey(
                        row.title,
                        row.location,
                        row.description,
                        row.startAt,
                        row.endAt
                    );
                    java.util.ArrayDeque<Long> bucket = discoveredOwnedByContent.get(contentKey);
                    if (bucket == null) {
                        bucket = new java.util.ArrayDeque<>();
                        discoveredOwnedByContent.put(contentKey, bucket);
                    }
                    bucket.addLast(row.id);
                }

                // Incremental diff: keep unchanged events untouched, insert only new/changed ones first.
                Map<String, Long> nextKeyMap = new LinkedHashMap<>();
                Set<Long> claimedEventIds = new LinkedHashSet<>();
                List<Long> activeEventIds = new ArrayList<>();
                JSONObject taskEventMap = new JSONObject();
                int courseCount = 0;
                int examCount = 0;
                int taskCount = 0;
                int expectedCount = eventLength;
                int insertedCount = 0;
                int limit = Math.min(eventLength, MAX_SYNC_EVENTS);

                for (int i = 0; i < limit; i++) {
                    JSONObject item = rawEvents.optJSONObject(i);
                    if (item == null) {
                        expectedCount = Math.max(0, expectedCount - 1);
                        continue;
                    }
                    String title = item.optString("title", "").trim();
                    long startAt = item.optLong("startAt", 0L);
                    long endAt = item.optLong("endAt", 0L);
                    if (title.isEmpty() || startAt <= 0L || endAt <= startAt) {
                        expectedCount = Math.max(0, expectedCount - 1);
                        continue;
                    }

                    String location = item.optString("location", "").trim();
                    String description = ensureSyncSignature(item.optString("description", "").trim());
                    String kind = item.optString("kind", "course");
                    String taskId = item.optString("taskId", "").trim();
                    List<Integer> reminders = extractReminderMinutes(item);

                    String fingerprint = buildEventFingerprint(
                        target.id,
                        kind,
                        taskId,
                        title,
                        location,
                        description,
                        startAt,
                        endAt,
                        reminders
                    );

                    // Reuse unchanged event on manual or auto sync if it still exists in the calendar,
                    // including orphaned owned events left behind after clearing app data or reinstalling.
                    if (nextKeyMap.containsKey(fingerprint)) {
                        continue;
                    }
                    Long reusedId = existingKeyMap.get(fingerprint);
                    boolean needsReminderRefresh = false;
                    if (reusedId != null && (reusedId <= 0L || claimedEventIds.contains(reusedId))) {
                        reusedId = null;
                    }
                    if (reusedId == null) {
                        String contentKey = buildOwnedContentKey(
                            title,
                            location,
                            description,
                            startAt,
                            endAt
                        );
                        java.util.ArrayDeque<Long> bucket = discoveredOwnedByContent.get(contentKey);
                        while (bucket != null && !bucket.isEmpty()) {
                            Long candidate = bucket.pollFirst();
                            if (candidate != null && candidate > 0L && !claimedEventIds.contains(candidate)) {
                                reusedId = candidate;
                                needsReminderRefresh = true;
                                break;
                            }
                        }
                    }
                    if (reusedId != null && reusedId > 0L
                        && !claimedEventIds.contains(reusedId)
                        && (discoveredEventIds.contains(reusedId) || eventExistsInCalendar(resolver, reusedId, target.id))) {
                        if (needsReminderRefresh) {
                            replaceEventReminders(resolver, reusedId, reminders);
                        }
                        claimedEventIds.add(reusedId);
                        nextKeyMap.put(fingerprint, reusedId);
                        activeEventIds.add(reusedId);
                        previousAllIds.remove(reusedId);
                        if ("exam".equals(kind)) {
                            examCount++;
                        } else if ("task".equals(kind)) {
                            taskCount++;
                            if (!taskId.isEmpty()) taskEventMap.put(taskId, reusedId);
                        } else {
                            courseCount++;
                        }
                        continue;
                    }

                    ContentValues values = new ContentValues();
                    values.put(CalendarContract.Events.CALENDAR_ID, target.id);
                    values.put(CalendarContract.Events.TITLE, title);
                    if (!location.isEmpty()) {
                        values.put(CalendarContract.Events.EVENT_LOCATION, location);
                    }
                    values.put(CalendarContract.Events.DESCRIPTION, description);
                    values.put(CalendarContract.Events.DTSTART, startAt);
                    values.put(CalendarContract.Events.DTEND, endAt);
                    values.put(CalendarContract.Events.EVENT_TIMEZONE, tz);
                    values.put(
                        CalendarContract.Events.AVAILABILITY,
                        CalendarContract.Events.AVAILABILITY_BUSY
                    );
                    values.put(
                        CalendarContract.Events.HAS_ALARM,
                        reminders.isEmpty() ? 0 : 1
                    );

                    Uri inserted = resolver.insert(CalendarContract.Events.CONTENT_URI, values);
                    if (inserted == null) continue;
                    long eventId = ContentUris.parseId(inserted);
                    if (eventId <= 0L) continue;

                    insertedCount++;
                    nextKeyMap.put(fingerprint, eventId);
                    activeEventIds.add(eventId);
                    if ("exam".equals(kind)) {
                        examCount++;
                    } else if ("task".equals(kind)) {
                        taskCount++;
                        if (!taskId.isEmpty()) {
                            taskEventMap.put(taskId, eventId);
                        }
                    } else {
                        courseCount++;
                    }

                    for (int minutes : reminders) {
                        try {
                            ContentValues reminder = new ContentValues();
                            reminder.put(CalendarContract.Reminders.EVENT_ID, eventId);
                            reminder.put(CalendarContract.Reminders.MINUTES, minutes);
                            reminder.put(
                                CalendarContract.Reminders.METHOD,
                                CalendarContract.Reminders.METHOD_ALERT
                            );
                            resolver.insert(CalendarContract.Reminders.CONTENT_URI, reminder);
                        } catch (Exception ignored) {
                            // Keep the calendar event even if an OEM calendar rejects extra reminder rows.
                        }
                    }
                }

                // Only AFTER all new events are safely inserted, delete obsolete events no longer in the schedule.
                int deletedObsolete = deleteEventIds(resolver, previousAllIds);

                long now = System.currentTimeMillis();
                saveSyncState(
                    prefs,
                    activeEventIds,
                    mapToJson(nextKeyMap),
                    taskEventMap,
                    target.id,
                    target.displayName,
                    courseCount,
                    examCount,
                    taskCount,
                    now,
                    true,
                    payloadHash
                );

                out = buildStatusLocked(context);
                out.put("ok", true);
                out.put("action", action);
                out.put("expectedCount", expectedCount);
                out.put("writtenCount", activeEventIds.size());
                out.put("insertedCount", insertedCount);
                out.put("deletedCount", deletedObsolete);
                return out;
            } catch (SecurityException e) {
                try {
                    out.put("ok", false);
                    out.put("action", action);
                    out.put("hasPermission", false);
                    out.put("permissionDenied", !autoMode);
                    if (!autoMode) {
                        out.put("error", "系统拒绝了日历写入权限，请在应用权限中允许日历访问。");
                    }
                } catch (Exception ignored) {}
                return out;
            } catch (Exception e) {
                try {
                    out.put("ok", false);
                    out.put("action", action);
                    out.put("hasPermission", hasPermissions(context));
                    if (!autoMode) {
                        out.put(
                            "error",
                            "写入系统日历失败：" + (e.getMessage() == null ? "请稍后重试" : e.getMessage())
                        );
                    }
                } catch (Exception ignored) {}
                return out;
            }
        }
    }

    /**
     * Immediately removes a single synced DDL calendar event when the user checks it off
     * from a home-screen widget or notification action without opening the app.
     */
    static boolean deleteSyncedTaskEvent(Context context, String taskId) {
        if (context == null || taskId == null || taskId.trim().isEmpty()) return false;
        synchronized (SYNC_LOCK) {
            if (!hasPermissions(context)) return false;
            SharedPreferences prefs = prefs(context);
            String mapRaw = prefs.getString(KEY_TASK_EVENT_MAP, "{}");
            try {
                JSONObject taskMap = new JSONObject(mapRaw);
                if (!taskMap.has(taskId)) return false;
                long eventId = taskMap.optLong(taskId, -1L);
                taskMap.remove(taskId);

                if (eventId > 0L) {
                    deleteOwnedEventById(context.getContentResolver(), eventId);
                }

                List<Long> ids = loadTrackedEventIds(prefs);
                ids.remove(Long.valueOf(eventId));
                JSONArray updatedIds = new JSONArray();
                for (Long id : ids) {
                    if (id != null && id > 0L) updatedIds.put(id);
                }

                Map<String, Long> keyMap = loadEventKeyMap(prefs);
                Iterator<Map.Entry<String, Long>> it = keyMap.entrySet().iterator();
                while (it.hasNext()) {
                    if (Long.valueOf(eventId).equals(it.next().getValue())) {
                        it.remove();
                    }
                }

                int nextTaskCount = Math.max(0, prefs.getInt(KEY_TASK_COUNT, 0) - 1);
                prefs.edit()
                    .putString(KEY_EVENT_IDS, updatedIds.toString())
                    .putString(KEY_EVENT_KEY_MAP, mapToJson(keyMap).toString())
                    .putString(KEY_TASK_EVENT_MAP, taskMap.toString())
                    .putInt(KEY_TASK_COUNT, nextTaskCount)
                    .remove(KEY_LAST_PAYLOAD_HASH)
                    .apply();
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }
    }

    static JSONObject clearSyncedEvents(Context context) {
        synchronized (SYNC_LOCK) {
            JSONObject out = new JSONObject();
            if (!hasPermissions(context)) {
                prefs(context).edit()
                    .remove(KEY_EVENT_IDS)
                    .remove(KEY_EVENT_KEY_MAP)
                    .remove(KEY_TASK_EVENT_MAP)
                    .remove(KEY_LAST_PAYLOAD_HASH)
                    .putBoolean(KEY_AUTO_SYNC_ENABLED, false)
                    .putInt(KEY_COURSE_COUNT, 0)
                    .putInt(KEY_EXAM_COUNT, 0)
                    .putInt(KEY_TASK_COUNT, 0)
                    .putLong(KEY_LAST_SYNC_AT, 0L)
                    .apply();
                try {
                    out.put("ok", false);
                    out.put("action", "clear");
                    out.put("hasPermission", false);
                    out.put("permissionDenied", true);
                    out.put("error", "未授予系统日历权限，已重置本地同步状态，系统日历中残留日程需授权后清除。");
                } catch (Exception ignored) {}
                return out;
            }

            try {
                SharedPreferences prefs = prefs(context);
                ContentResolver resolver = context.getContentResolver();
                int deleted = deleteTrackedEvents(context, prefs);
                List<Long> remainingOwned = new ArrayList<>();
                for (OwnedEventRow row : findOwnedEventsInCalendar(resolver, null)) {
                    remainingOwned.add(row.id);
                }
                if (!remainingOwned.isEmpty()) {
                    deleted += deleteEventIds(resolver, remainingOwned);
                }
                try {
                    deleted += resolver.delete(
                        CalendarContract.Events.CONTENT_URI,
                        OWNED_EVENT_SELECTION,
                        OWNED_EVENT_ARGS
                    );
                } catch (Exception ignored) {}
                prefs.edit()
                    .remove(KEY_EVENT_IDS)
                    .remove(KEY_EVENT_KEY_MAP)
                    .remove(KEY_TASK_EVENT_MAP)
                    .remove(KEY_LAST_PAYLOAD_HASH)
                    .putBoolean(KEY_AUTO_SYNC_ENABLED, false)
                    .putInt(KEY_COURSE_COUNT, 0)
                    .putInt(KEY_EXAM_COUNT, 0)
                    .putInt(KEY_TASK_COUNT, 0)
                    .putLong(KEY_LAST_SYNC_AT, 0L)
                    .apply();
                out = buildStatusLocked(context);
                out.put("ok", true);
                out.put("action", "clear");
                out.put("deletedCount", deleted);
                return out;
            } catch (Exception e) {
                try {
                    out.put("ok", false);
                    out.put("action", "clear");
                    out.put("hasPermission", hasPermissions(context));
                    out.put(
                        "error",
                        "清除日历日程失败：" + (e.getMessage() == null ? "请稍后重试" : e.getMessage())
                    );
                } catch (Exception ignored) {}
                return out;
            }
        }
    }

    private static boolean eventExistsInCalendar(
        ContentResolver resolver,
        long eventId,
        long calendarId
    ) {
        Cursor cursor = null;
        try {
            Uri uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId);
            cursor = resolver.query(
                uri,
                new String[] {
                    CalendarContract.Events.CALENDAR_ID,
                    CalendarContract.Events.DELETED,
                    CalendarContract.Events.DESCRIPTION,
                },
                null,
                null,
                null
            );
            if (cursor == null || !cursor.moveToFirst()) return false;
            long rowCalId = cursor.getLong(0);
            int deleted = cursor.getInt(1);
            String desc = safeTrim(cursor.getString(2));
            return rowCalId == calendarId && deleted == 0 && desc.contains(SYNC_SIGNATURE);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {}
            }
        }
    }

    private static String buildEventFingerprint(
        long calendarId,
        String kind,
        String taskId,
        String title,
        String location,
        String description,
        long startAt,
        long endAt,
        List<Integer> reminders
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append(calendarId).append('|')
            .append(kind).append('|')
            .append(taskId == null ? "" : taskId).append('|')
            .append(startAt).append('|')
            .append(endAt).append('|')
            .append(title).append('|')
            .append(location).append('|')
            .append(description).append('|');
        for (int i = 0; i < reminders.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(reminders.get(i));
        }
        return sha256(sb.toString()).substring(0, 24);
    }

    private static List<Integer> extractReminderMinutes(JSONObject item) {
        Set<Integer> unique = new LinkedHashSet<>();
        JSONArray list = item.optJSONArray("reminderMinutesList");
        if (list != null) {
            for (int i = 0; i < list.length() && unique.size() < 6; i++) {
                int val = list.optInt(i, -1);
                if (val >= 0 && val <= MAX_REMINDER_MINUTES) {
                    unique.add(val);
                }
            }
            return new ArrayList<>(unique);
        }
        int single = item.optInt("reminderMinutes", 30);
        if (single >= 0 && single <= MAX_REMINDER_MINUTES) {
            unique.add(single);
        }
        return new ArrayList<>(unique);
    }

    static List<CalendarInfo> listWritableCalendars(Context context) {
        List<CalendarInfo> result = new ArrayList<>();
        if (!hasPermissions(context)) return result;

        String[] projection = new String[] {
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.VISIBLE,
        };
        String selection = CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + " >= ? AND "
            + CalendarContract.Calendars.DELETED + " != 1";
        String[] selectionArgs = new String[] {
            String.valueOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR),
        };

        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            );
            if (cursor == null) return result;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String display = safeTrim(cursor.getString(1));
                String accountName = safeTrim(cursor.getString(2));
                String accountType = safeTrim(cursor.getString(3));
                int access = cursor.getInt(4);
                boolean primary = cursor.getInt(5) == 1;
                boolean visible = cursor.getInt(6) != 0;

                if (access < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue;
                String lower = (display + " " + accountName + " " + accountType)
                    .toLowerCase(Locale.ROOT);
                if (lower.contains("holiday") || lower.contains("birthday") || lower.contains("节假日") || lower.contains("生日")) {
                    continue;
                }

                String label = buildFriendlyCalendarLabel(display, accountName, accountType);
                int rank = scoreCalendar(display, accountName, accountType, primary, visible);
                result.add(new CalendarInfo(id, label, accountName, accountType, primary, visible, rank));
            }
        } catch (Exception ignored) {
            // Return whatever writable calendars were discovered safely.
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {}
            }
        }

        Collections.sort(
            result,
            new Comparator<CalendarInfo>() {
                @Override
                public int compare(CalendarInfo a, CalendarInfo b) {
                    int cmp = Integer.compare(b.rank, a.rank);
                    if (cmp != 0) return cmp;
                    return Long.compare(a.id, b.id);
                }
            }
        );
        return result;
    }

    private static int scoreCalendar(
        String display,
        String accountName,
        String accountType,
        boolean primary,
        boolean visible
    ) {
        int score = 0;
        if (visible) score += 100;
        if (primary) score += 50;
        String lowerType = accountType.toLowerCase(Locale.ROOT);
        String lowerName = (display + " " + accountName).toLowerCase(Locale.ROOT);
        boolean isLocal =
            CalendarContract.ACCOUNT_TYPE_LOCAL.equalsIgnoreCase(accountType)
                || lowerType.contains("local")
                || lowerType.contains("vivo")
                || lowerType.contains("bbk")
                || lowerType.contains("xiaomi")
                || lowerType.contains("miui")
                || lowerType.contains("huawei")
                || lowerType.contains("honor")
                || lowerType.contains("oppo")
                || lowerType.contains("coloros")
                || lowerType.contains("oplus")
                || lowerName.contains("本地")
                || lowerName.contains("我的日历")
                || lowerName.contains("手机")
                || lowerName.contains("phone");
        if (isLocal) score += 80;
        if (lowerName.contains("vivo") || lowerName.contains("local") || lowerName.contains("本地")) {
            score += 20;
        }
        return score;
    }

    private static String buildFriendlyCalendarLabel(
        String display,
        String accountName,
        String accountType
    ) {
        if (!display.isEmpty() && !display.equalsIgnoreCase("local")) {
            return display;
        }
        if (CalendarContract.ACCOUNT_TYPE_LOCAL.equalsIgnoreCase(accountType)
            || accountType.toLowerCase(Locale.ROOT).contains("local")
            || accountName.toLowerCase(Locale.ROOT).contains("local")) {
            return "本地日历";
        }
        if (!accountName.isEmpty()) return accountName;
        return "系统日历";
    }

    private static CalendarInfo resolveTargetCalendar(
        List<CalendarInfo> calendars,
        long preferredId
    ) {
        if (calendars == null || calendars.isEmpty()) return null;
        if (preferredId > 0L) {
            for (CalendarInfo item : calendars) {
                if (item.id == preferredId) return item;
            }
        }
        return calendars.get(0);
    }

    private static JSONArray calendarsToJson(List<CalendarInfo> calendars) {
        JSONArray arr = new JSONArray();
        for (CalendarInfo item : calendars) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", item.id);
                obj.put("name", item.displayName);
                obj.put("primary", item.primary);
                obj.put("visible", item.visible);
                arr.put(obj);
            } catch (Exception ignored) {}
        }
        return arr;
    }

    private static final class OwnedEventRow {
        final long id;
        final String title;
        final String location;
        final String description;
        final long startAt;
        final long endAt;

        OwnedEventRow(
            long id,
            String title,
            String location,
            String description,
            long startAt,
            long endAt
        ) {
            this.id = id;
            this.title = title;
            this.location = location;
            this.description = description;
            this.startAt = startAt;
            this.endAt = endAt;
        }
    }

    private static String buildOwnedContentKey(
        String title,
        String location,
        String description,
        long startAt,
        long endAt
    ) {
        return safeTrim(title)
            + "|"
            + startAt
            + "|"
            + endAt
            + "|"
            + safeTrim(location)
            + "|"
            + safeTrim(description);
    }

    private static List<OwnedEventRow> findOwnedEventsInCalendar(
        ContentResolver resolver,
        Long calendarIdOrNull
    ) {
        List<OwnedEventRow> rows = new ArrayList<>();
        if (resolver == null) return rows;
        Cursor cursor = null;
        try {
            String selection =
                calendarIdOrNull != null
                    ? CalendarContract.Events.CALENDAR_ID
                        + "=? AND "
                        + CalendarContract.Events.DELETED
                        + "=0 AND "
                        + OWNED_EVENT_SELECTION
                    : CalendarContract.Events.DELETED + "=0 AND " + OWNED_EVENT_SELECTION;
            String[] args =
                calendarIdOrNull != null
                    ? new String[] {
                        String.valueOf(calendarIdOrNull),
                        OWNED_EVENT_ARGS[0],
                    }
                    : OWNED_EVENT_ARGS;
            cursor = resolver.query(
                CalendarContract.Events.CONTENT_URI,
                new String[] {
                    CalendarContract.Events._ID,
                    CalendarContract.Events.TITLE,
                    CalendarContract.Events.EVENT_LOCATION,
                    CalendarContract.Events.DESCRIPTION,
                    CalendarContract.Events.DTSTART,
                    CalendarContract.Events.DTEND,
                },
                selection,
                args,
                null
            );
            if (cursor == null) return rows;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                if (id <= 0L) continue;
                rows.add(
                    new OwnedEventRow(
                        id,
                        safeTrim(cursor.getString(1)),
                        safeTrim(cursor.getString(2)),
                        safeTrim(cursor.getString(3)),
                        cursor.getLong(4),
                        cursor.getLong(5)
                    )
                );
            }
        } catch (Exception ignored) {
            // Fall back cleanly if an OEM calendar provider restricts broad queries.
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {}
            }
        }
        return rows;
    }

    private static boolean isOwnedEvent(ContentResolver resolver, long eventId) {
        if (resolver == null || eventId <= 0L) return false;
        Cursor cursor = null;
        try {
            Uri uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId);
            cursor = resolver.query(
                uri,
                new String[] {
                    CalendarContract.Events.DELETED,
                    CalendarContract.Events.DESCRIPTION,
                },
                null,
                null,
                null
            );
            if (cursor == null || !cursor.moveToFirst()) return false;
            int deleted = cursor.getInt(0);
            String desc = safeTrim(cursor.getString(1));
            return deleted == 0 && desc.contains(SYNC_SIGNATURE);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {}
            }
        }
    }

    private static int deleteOwnedEventById(ContentResolver resolver, long eventId) {
        if (!isOwnedEvent(resolver, eventId)) return 0;
        int rows = 0;
        try {
            rows = resolver.delete(
                CalendarContract.Events.CONTENT_URI,
                CalendarContract.Events._ID + "=?",
                new String[] { String.valueOf(eventId) }
            );
        } catch (Exception ignored) {}
        if (rows > 0) return rows;
        try {
            Uri uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId);
            rows = resolver.delete(uri, null, null);
        } catch (Exception ignored) {}
        return rows;
    }

    private static int deleteEventIds(ContentResolver resolver, Iterable<Long> ids) {
        int deleted = 0;
        for (Long id : ids) {
            if (id == null || id <= 0L) continue;
            deleted += deleteOwnedEventById(resolver, id);
        }
        return deleted;
    }

    private static int deleteTrackedEvents(Context context, SharedPreferences prefs) {
        List<Long> ids = loadTrackedEventIds(prefs);
        if (ids.isEmpty()) return 0;
        return deleteEventIds(context.getContentResolver(), ids);
    }

    private static String ensureSyncSignature(String description) {
        if (description == null || description.isEmpty()) return SYNC_SIGNATURE;
        if (description.contains(SYNC_SIGNATURE)) return description;
        return description + "\n" + SYNC_SIGNATURE;
    }

    private static Map<String, Long> loadEventKeyMap(SharedPreferences prefs) {
        Map<String, Long> out = new HashMap<>();
        String raw = prefs.getString(KEY_EVENT_KEY_MAP, "{}");
        try {
            JSONObject obj = new JSONObject(raw);
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                long id = obj.optLong(k, -1L);
                if (k != null && !k.isEmpty() && id > 0L) {
                    out.put(k, id);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static JSONObject mapToJson(Map<String, Long> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, Long> entry : map.entrySet()) {
            try {
                if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0L) {
                    obj.put(entry.getKey(), entry.getValue());
                }
            } catch (Exception ignored) {}
        }
        return obj;
    }

    private static List<Long> loadTrackedEventIds(SharedPreferences prefs) {
        List<Long> ids = new ArrayList<>();
        String raw = prefs.getString(KEY_EVENT_IDS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                long id = arr.optLong(i, -1L);
                if (id > 0L) ids.add(id);
            }
        } catch (Exception ignored) {}
        return ids;
    }

    private static void saveSyncState(
        SharedPreferences prefs,
        List<Long> eventIds,
        JSONObject eventKeyMap,
        JSONObject taskEventMap,
        long targetCalId,
        String targetCalName,
        int courseCount,
        int examCount,
        int taskCount,
        long lastSyncAt,
        boolean autoSyncEnabled,
        String payloadHash
    ) {
        JSONArray arr = new JSONArray();
        for (Long id : eventIds) {
            if (id != null && id > 0L) arr.put(id);
        }
        prefs.edit()
            .putString(KEY_EVENT_IDS, arr.toString())
            .putString(KEY_EVENT_KEY_MAP, eventKeyMap == null ? "{}" : eventKeyMap.toString())
            .putString(KEY_TASK_EVENT_MAP, taskEventMap == null ? "{}" : taskEventMap.toString())
            .putLong(KEY_TARGET_CAL_ID, targetCalId)
            .putString(KEY_TARGET_CAL_NAME, targetCalName == null ? "" : targetCalName)
            .putInt(KEY_COURSE_COUNT, courseCount)
            .putInt(KEY_EXAM_COUNT, examCount)
            .putInt(KEY_TASK_COUNT, taskCount)
            .putLong(KEY_LAST_SYNC_AT, lastSyncAt)
            .putBoolean(KEY_AUTO_SYNC_ENABLED, autoSyncEnabled)
            .putString(KEY_LAST_PAYLOAD_HASH, payloadHash == null ? "" : payloadHash)
            .apply();
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (Exception ignored) {
            return String.valueOf(input.hashCode());
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void replaceEventReminders(
        ContentResolver resolver,
        long eventId,
        List<Integer> reminders
    ) {
        try {
            resolver.delete(
                CalendarContract.Reminders.CONTENT_URI,
                CalendarContract.Reminders.EVENT_ID + "=?",
                new String[] { String.valueOf(eventId) }
            );
            if (reminders != null) {
                for (Integer mins : reminders) {
                    if (mins == null || mins < 0 || mins > MAX_REMINDER_MINUTES) continue;
                    ContentValues rv = new ContentValues();
                    rv.put(CalendarContract.Reminders.EVENT_ID, eventId);
                    rv.put(CalendarContract.Reminders.MINUTES, mins);
                    rv.put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT);
                    resolver.insert(CalendarContract.Reminders.CONTENT_URI, rv);
                }
            }
        } catch (Exception ignored) {}
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }
}
