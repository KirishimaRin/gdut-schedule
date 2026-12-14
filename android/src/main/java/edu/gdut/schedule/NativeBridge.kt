package edu.gdut.schedule

import android.app.Activity
import android.content.Context
import android.content.Intent
import edu.gdut.schedule.domain.CalendarSyncEvent
import edu.gdut.schedule.domain.FocusEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class FocusStatusSnapshot(
    val ready: Boolean = false,
    val supported: Boolean = false,
    val vendorMode: String = "standard",
    val brandFamily: String = "standard",
    val conclusionLabel: String = "",
    val notice: String = "",
    val notifications: Boolean = false,
    val channelEnabled: Boolean = false,
    val exactAlarmAllowed: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val promotedAllowed: Boolean? = null,
    val focusAllowed: Boolean = false,
    val deviceLabel: String = "",
    val appVersion: String = BuildConfig.VERSION_NAME,
)

data class CalendarTargetInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val primary: Boolean,
)

data class CalendarSyncStatusSnapshot(
    val hasPermission: Boolean = false,
    val autoSyncEnabled: Boolean = false,
    val targetCalendarId: Long = -1L,
    val targetCalendarName: String = "",
    val syncedCourseCount: Int = 0,
    val syncedExamCount: Int = 0,
    val syncedTaskCount: Int = 0,
    val lastSyncAt: Long = 0L,
    val calendars: List<CalendarTargetInfo> = emptyList(),
    val error: String = "",
)

data class AppUpdateInfo(
    val ok: Boolean = false,
    val hasUpdate: Boolean = false,
    val source: String = "",
    val currentVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val latestVersionCode: Long = 0L,
    val latestVersionName: String = "",
    val releaseTitle: String = "",
    val releaseUrl: String = "https://github.com/${BuildConfig.UPDATE_REPO}/releases/latest",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val downloadUrls: List<String> = emptyList(),
    val notes: List<String> = emptyList(),
    val error: String = "",
)

data class WidgetAppearanceSnapshot(
    val hasImage: Boolean = false,
    val bgOpacity: Int = 95,
    val scrimAlpha: Int = 35,
    val scalePercent: Int = 100,
    val offsetX: Int = 0,
    val offsetY: Int = 0,
)

/**
 * Package-scoped bridge exposing existing Android native helpers (Widgets, Focus Notifications,
 * System Calendar, In-App Updater) as clean coroutine APIs without blocking the UI thread.
 */
object NativeBridge {
    fun widgetBgFile(context: Context): File = WidgetStyleHelper.widgetBgFile(context)
    fun widgetBgSourceFile(context: Context): File = WidgetStyleHelper.widgetBgSourceFile(context)
    fun widgetBgDraftFile(context: Context): File = WidgetStyleHelper.widgetBgDraftFile(context)

    suspend fun getWidgetAppearance(context: Context): WidgetAppearanceSnapshot = withContext(Dispatchers.IO) {
        val json = try {
            JSONObject(WidgetDataStore.getWidgetAppearanceJson(context))
        } catch (_: Exception) {
            JSONObject()
        }
        WidgetAppearanceSnapshot(
            hasImage = json.optBoolean("hasImage", false),
            bgOpacity = json.optInt("bgOpacity", WidgetDataStore.DEFAULT_BG_OPACITY),
            scrimAlpha = json.optInt("scrimAlpha", WidgetDataStore.DEFAULT_SCRIM_ALPHA),
            scalePercent = json.optInt("scalePercent", 100),
            offsetX = json.optInt("offsetX", 0),
            offsetY = json.optInt("offsetY", 0),
        )
    }

    suspend fun setWidgetBgEnabled(context: Context, enabled: Boolean) = withContext(Dispatchers.IO) {
        WidgetDataStore.setWidgetBgEnabled(context, enabled)
    }

    suspend fun setWidgetAppearance(
        context: Context,
        bgOpacity: Int,
        scrimAlpha: Int,
        scalePercent: Int,
        offsetX: Int,
        offsetY: Int,
    ) = withContext(Dispatchers.IO) {
        WidgetDataStore.setWidgetCrop(context, scalePercent, offsetX, offsetY)
        WidgetDataStore.setWidgetAppearance(context, bgOpacity, scrimAlpha)
    }

    suspend fun refreshAllWidgets(context: Context) = withContext(Dispatchers.IO) {
        WidgetDataStore.refreshAllWidgets(context)
    }

    suspend fun saveWidgetData(context: Context, json: String) = withContext(Dispatchers.IO) {
        WidgetDataStore.saveWidgetData(context, json)
    }

    suspend fun consumeCompletedWidgetTaskIds(context: Context): List<String> = withContext(Dispatchers.IO) {
        if (!WidgetDataStore.hasCompletedTaskIds(context)) return@withContext emptyList()
        val arr = try {
            JSONArray(WidgetDataStore.consumeCompletedTaskIds(context))
        } catch (_: Exception) {
            JSONArray()
        }
        buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            }
        }
    }

    suspend fun clearWidgets(context: Context) = withContext(Dispatchers.IO) {
        WidgetDataStore.clearAll(context)
        FocusScheduler.cancelWidgetRefreshAlarms(context)
    }

    suspend fun replaceFocusEvents(context: Context, events: List<FocusEvent>) = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        for (e in events) arr.put(focusEventToJson(e))
        FocusScheduler.replaceEvents(context, arr.toString())
    }

    suspend fun restoreFocusIfDue(context: Context) = withContext(Dispatchers.IO) {
        FocusScheduler.restoreIfDue(context, 12L * 60L * 60L * 1000L)
    }

    suspend fun pinTaskToIsland(context: Context, event: FocusEvent) = withContext(Dispatchers.IO) {
        CourseReminderReceiver.ensureChannel(context)
        val obj = focusEventToJson(event)
        FocusNotificationDispatcher.showTimedNotice(context, obj, CourseReminderReceiver.PINNED_TASK_NOTIFICATION_ID)
        WidgetDataStore.setPinnedTaskId(context, event.taskId)
    }

    suspend fun unpinTaskFromIsland(context: Context, taskId: String) = withContext(Dispatchers.IO) {
        WidgetDataStore.clearPinnedTaskIfMatches(context, taskId)
        FocusNotificationDispatcher.cancel(context, CourseReminderReceiver.PINNED_TASK_NOTIFICATION_ID)
    }

    suspend fun getFocusStatus(context: Context): FocusStatusSnapshot = withContext(Dispatchers.IO) {
        val raw = FocusScheduler.status(context, "focus-${System.currentTimeMillis()}")
        val obj = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
        FocusStatusSnapshot(
            ready = obj.optBoolean("ready", false),
            supported = obj.optBoolean("supported", false),
            vendorMode = obj.optString("vendorMode", "standard"),
            brandFamily = obj.optString("brandFamily", "standard"),
            conclusionLabel = obj.optString("conclusionLabel", ""),
            notice = obj.optString("notice", ""),
            notifications = obj.optBoolean("notifications", false),
            channelEnabled = obj.optBoolean("channelEnabled", false),
            exactAlarmAllowed = obj.optBoolean("exactAlarmAllowed", false),
            batteryUnrestricted = obj.optBoolean("batteryUnrestricted", false),
            promotedAllowed = if (obj.isNull("promotedNotificationsAllowed")) null else obj.optBoolean("promotedNotificationsAllowed"),
            focusAllowed = obj.optBoolean("permission", false),
            deviceLabel = "${obj.optString("brand", "")} ${obj.optString("model", "")} · Android ${obj.optString("androidRelease", "")}".trim(),
            appVersion = obj.optString("appVersion", BuildConfig.VERSION_NAME),
        )
    }

    fun showTestNotification(context: Context, scene: String): Boolean = when (scene) {
        "exam" -> FocusScheduler.showExamTest(context)
        "course-day" -> FocusScheduler.showCourseDayTest(context)
        else -> FocusScheduler.showTest(context)
    }

    fun cancelTestNotifications(context: Context) = FocusScheduler.cancelTest(context)
    fun openNotificationSettings(context: Context) = FocusScheduler.openSettings(context)
    fun openPromotedSettings(context: Context) = FocusScheduler.openPromotedNotificationSettings(context)
    fun openExactAlarmSettings(context: Context) = FocusScheduler.openExactAlarmSettings(context)
    fun openBatterySettings(context: Context) = FocusScheduler.openBatterySettings(context)
    fun openAutostartSettings(context: Context) = FocusScheduler.openBackgroundSettings(context)

    fun hasCalendarPermissions(context: Context): Boolean = CalendarSyncHelper.hasPermissions(context)

    suspend fun getCalendarStatus(context: Context): CalendarSyncStatusSnapshot = withContext(Dispatchers.IO) {
        parseCalendarStatus(CalendarSyncHelper.getStatus(context))
    }

    suspend fun syncCalendarEvents(
        context: Context,
        events: List<CalendarSyncEvent>,
        targetCalendarId: Long,
        autoSync: Boolean,
    ): CalendarSyncStatusSnapshot = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        for (ev in events) {
            val o = JSONObject()
                .put("kind", ev.kind)
                .put("title", ev.title)
                .put("location", ev.location)
                .put("description", ev.description)
                .put("startAt", ev.startAt)
                .put("endAt", ev.endAt)
            if (ev.taskId.isNotEmpty()) o.put("taskId", ev.taskId)
            if (ev.reminderMinutes != null) o.put("reminderMinutes", ev.reminderMinutes)
            if (ev.reminderMinutesList != null) {
                o.put("reminderMinutesList", JSONArray(ev.reminderMinutesList))
            }
            arr.put(o)
        }
        val payload = JSONObject()
            .put("events", arr)
            .put("targetCalendarId", targetCalendarId)
            .put("autoSync", autoSync)
        parseCalendarStatus(CalendarSyncHelper.syncEvents(context, payload.toString(), autoSync))
    }

    suspend fun clearCalendarEvents(context: Context): CalendarSyncStatusSnapshot = withContext(Dispatchers.IO) {
        parseCalendarStatus(CalendarSyncHelper.clearSyncedEvents(context))
    }

    suspend fun deleteSyncedCalendarTask(context: Context, taskId: String) = withContext(Dispatchers.IO) {
        CalendarSyncHelper.deleteSyncedTaskEvent(context, taskId)
    }

    suspend fun checkAppUpdate(context: Context): AppUpdateInfo = withContext(Dispatchers.IO) {
        val obj = AppUpdateHelper.checkForUpdate(context)
        val urls = buildList {
            val arr = obj.optJSONArray("downloadUrls")
            if (arr != null) for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        val notes = buildList {
            val arr = obj.optJSONArray("notes")
            if (arr != null) for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        AppUpdateInfo(
            ok = obj.optBoolean("ok", false),
            hasUpdate = obj.optBoolean("hasUpdate", false),
            source = obj.optString("source", ""),
            currentVersionCode = obj.optLong("currentVersionCode", BuildConfig.VERSION_CODE.toLong()),
            currentVersionName = obj.optString("currentVersionName", BuildConfig.VERSION_NAME),
            latestVersionCode = obj.optLong("latestVersionCode", 0L),
            latestVersionName = obj.optString("latestVersionName", ""),
            releaseTitle = obj.optString("releaseTitle", ""),
            releaseUrl = obj.optString("releaseUrl", "https://github.com/${BuildConfig.UPDATE_REPO}/releases/latest"),
            sha256 = obj.optString("sha256", ""),
            sizeBytes = obj.optLong("sizeBytes", 0L),
            downloadUrls = urls,
            notes = notes,
            error = obj.optString("error", ""),
        )
    }

    suspend fun downloadAndVerifyUpdateApk(
        context: Context,
        urls: List<String>,
        expectedSha256: String,
        cancelled: AtomicBoolean,
        onProgress: (percent: Int, statusText: String) -> Unit,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val result = AppUpdateHelper.downloadAndVerifyApk(
            context,
            urls,
            expectedSha256,
            cancelled,
        ) { pct, _, _, text ->
            AppUpdateHelper.showDownloadNotification(context, pct, text)
            onProgress(pct, text)
        }
        val ok = result.optBoolean("ok", false)
        if (ok) {
            AppUpdateHelper.showReadyToInstallNotification(context)
            true to "校验通过，准备安装"
        } else {
            AppUpdateHelper.cancelDownloadNotification(context)
            false to result.optString("error", "下载失败")
        }
    }

    fun launchUpdateInstaller(activity: Activity): String = AppUpdateHelper.launchInstaller(activity)
    fun consumeInstallNonce(intent: Intent?): Boolean = AppUpdateHelper.consumeInstallNonce(intent)
    suspend fun cleanupStaleUpdateApk(context: Context) = withContext(Dispatchers.IO) {
        AppUpdateHelper.cleanupStaleCachedApk(context)
    }

    private fun parseCalendarStatus(obj: JSONObject): CalendarSyncStatusSnapshot {
        val cals = buildList {
            val arr = obj.optJSONArray("calendars")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val c = arr.optJSONObject(i) ?: continue
                    add(
                        CalendarTargetInfo(
                            id = c.optLong("id", -1L),
                            displayName = c.optString("displayName", "日历"),
                            accountName = c.optString("accountName", ""),
                            primary = c.optBoolean("primary", false),
                        )
                    )
                }
            }
        }
        return CalendarSyncStatusSnapshot(
            hasPermission = obj.optBoolean("hasPermission", false),
            autoSyncEnabled = obj.optBoolean("autoSyncEnabled", false),
            targetCalendarId = obj.optLong("targetCalendarId", -1L),
            targetCalendarName = obj.optString("targetCalendarName", ""),
            syncedCourseCount = obj.optInt("syncedCourseCount", 0),
            syncedExamCount = obj.optInt("syncedExamCount", 0),
            syncedTaskCount = obj.optInt("syncedTaskCount", 0),
            lastSyncAt = obj.optLong("lastSyncAt", 0L),
            calendars = cals,
            error = obj.optString("error", ""),
        )
    }

    private fun focusEventToJson(e: FocusEvent): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("kind", e.kind)
        put("title", e.title)
        put("content", e.content)
        put("startAt", e.startAt)
        put("endAt", e.endAt)
        put("notifyAt", e.notifyAt)
        put("expireAt", e.expireAt)
        put("silent", e.silent)
        if (e.timeLabel.isNotEmpty()) put("timeLabel", e.timeLabel)
        if (e.room.isNotEmpty()) put("room", e.room)
        if (e.course.isNotEmpty()) put("course", e.course)
        if (e.periodLabel.isNotEmpty()) put("periodLabel", e.periodLabel)
        if (e.anchorTitle.isNotEmpty()) put("anchorTitle", e.anchorTitle)
        if (e.chipLeft.isNotEmpty()) put("chipLeft", e.chipLeft)
        if (e.chipRight.isNotEmpty()) put("chipRight", e.chipRight)
        if (e.chipBadge.isNotEmpty()) put("chipBadge", e.chipBadge)
        if (e.dateKey.isNotEmpty()) put("dateKey", e.dateKey)
        if (e.source.isNotEmpty()) put("source", e.source)
        if (e.taskId.isNotEmpty()) put("taskId", e.taskId)
        if (e.targetDate.isNotEmpty()) put("targetDate", e.targetDate)
        if (e.examCount > 0) put("examCount", e.examCount)
    }
}
