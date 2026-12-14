package edu.gdut.schedule.data

import android.content.Context
import edu.gdut.schedule.NativeBridge
import edu.gdut.schedule.domain.BackgroundSettings
import edu.gdut.schedule.domain.CalendarSyncPrefs
import edu.gdut.schedule.domain.CourseOccurrence
import edu.gdut.schedule.domain.CustomCourseRule
import edu.gdut.schedule.domain.ExamDomain
import edu.gdut.schedule.domain.ExamRecord
import edu.gdut.schedule.domain.GradeDomain
import edu.gdut.schedule.domain.GradeRecord
import edu.gdut.schedule.domain.GradeSplit
import edu.gdut.schedule.domain.HiddenSchoolEntry
import edu.gdut.schedule.domain.ReminderSettings
import edu.gdut.schedule.domain.ScheduleDomain
import edu.gdut.schedule.domain.TaskDomain
import edu.gdut.schedule.domain.TaskRecord
import edu.gdut.schedule.domain.ThemeMode
import edu.gdut.schedule.domain.WeekAnchor
import edu.gdut.schedule.domain.WeekendMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class PersistedStoreState(
    val semester: String = ScheduleDomain.detectDefaultSemester(),
    val schoolCourses: List<CourseOccurrence> = emptyList(),
    val customCourseRules: List<CustomCourseRule> = emptyList(),
    val hiddenSchoolEntries: List<HiddenSchoolEntry> = emptyList(),
    val anchor: WeekAnchor? = null,
    val fetchedAt: Long? = null,
    val officialExams: List<ExamRecord> = emptyList(),
    val customExams: List<ExamRecord> = emptyList(),
    val examFetchedAt: Long? = null,
    val tasks: List<TaskRecord> = emptyList(),
    val grades: List<GradeRecord> = emptyList(),
    val gradeFetchedAt: Long? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val weekendMode: WeekendMode = WeekendMode.AUTO,
    val reminderSettings: ReminderSettings = ReminderSettings(),
    val backgroundSettings: BackgroundSettings = BackgroundSettings(),
    val calendarSyncPrefs: CalendarSyncPrefs = CalendarSyncPrefs(),
    val onboardingSeen: Boolean = false,
)

/**
 * Atomic file-backed local-first store (eliminates WebView localStorage quota limits)
 * plus synchronized native Widget + Focus notification + Calendar event projection.
 */
class ScheduleRepository(private val appContext: Context) {
    private val storeDir = File(appContext.filesDir, "store")
    private val stateFile = File(storeDir, "gdut_state_v4.json")
    private val ioLock = Any()

    suspend fun load(): PersistedStoreState = withContext(Dispatchers.IO) {
        synchronized(ioLock) {
            if (!stateFile.isFile) return@withContext PersistedStoreState()
            try {
                val raw = stateFile.readText(StandardCharsets.UTF_8)
                deserializeState(JSONObject(raw))
            } catch (_: Exception) {
                PersistedStoreState()
            }
        }
    }

    suspend fun save(state: PersistedStoreState) = withContext(Dispatchers.IO) {
        synchronized(ioLock) {
            storeDir.mkdirs()
            val tmp = File(storeDir, "gdut_state_v4.json.tmp")
            tmp.writeText(serializeState(state).toString(), StandardCharsets.UTF_8)
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(serializeState(state).toString(), StandardCharsets.UTF_8)
                tmp.delete()
            }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        synchronized(ioLock) {
            stateFile.delete()
        }
        BackgroundMediaManager.clearAppBackgroundFiles(appContext)
        BackgroundMediaManager.clearWidgetBackground(appContext)
        GdutEduClient.clearSessionCookies()
        NativeBridge.replaceFocusEvents(appContext, emptyList())
        NativeBridge.clearWidgets(appContext)
        NativeBridge.clearCalendarEvents(appContext)
    }

    /** Push derived courses/tasks/reminders to desktop widgets and system focus scheduler. */
    suspend fun pushDerivedToNative(state: PersistedStoreState, dedupNativeWhenCalendar: Boolean) {
        val visibleCourses = ScheduleDomain.buildVisibleCourseOccurrences(
            schoolCourses = state.schoolCourses,
            customRules = state.customCourseRules,
            hiddenSchoolKeys = state.hiddenSchoolEntries.map { it.key }.toSet(),
            anchor = state.anchor,
        )
        val mergedExams = ExamDomain.mergeExamLists(state.officialExams, state.customExams)

        // 1. Desktop widgets payload (includes 35-day coursesByDate for offline midnight rollover)
        val widgetJson = buildWidgetDataJson(visibleCourses, state.tasks, state.anchor)
        NativeBridge.saveWidgetData(appContext, widgetJson)

        // 2. Focus / Island notifications
        val calStatus = NativeBridge.getCalendarStatus(appContext)
        val skipNativeBecauseCalendar = dedupNativeWhenCalendar && calStatus.autoSyncEnabled && calStatus.hasPermission
        if (skipNativeBecauseCalendar) {
            NativeBridge.replaceFocusEvents(appContext, emptyList())
        } else {
            val nowMs = System.currentTimeMillis()
            val courseEvents = ScheduleDomain.buildCourseEvents(
                courses = visibleCourses,
                anchor = state.anchor,
                nowMs = nowMs,
                leadMinutes = state.reminderSettings.leadMinutes,
                afterStartMinutes = state.reminderSettings.afterStartMinutes,
            )
            val examEvents = ExamDomain.buildExamReminderEvents(
                exams = mergedExams,
                nowMs = nowMs,
                leadMinutes = state.reminderSettings.examLeadMinutes,
            )
            val taskEvents = TaskDomain.buildTaskReminderEvents(
                tasks = state.tasks,
                nowMs = nowMs,
            )
            val dailyEvents = ScheduleDomain.buildDailyCourseReminderEvents(
                courses = visibleCourses,
                anchor = state.anchor,
                nowMs = nowMs,
                days = 30,
                reminderTime = state.reminderSettings.dailyReminderTime,
                displayMinutes = state.reminderSettings.dailyDisplayMinutes,
                upcomingSummaryForDate = { atMs ->
                    TaskDomain.buildUpcomingScheduleSummary(mergedExams, state.tasks, atMs, days = 7)
                },
            )
            NativeBridge.replaceFocusEvents(appContext, courseEvents + examEvents + taskEvents + dailyEvents)
        }
    }

    private fun buildWidgetDataJson(
        visibleCourses: List<CourseOccurrence>,
        tasks: List<TaskRecord>,
        anchor: WeekAnchor?,
    ): String {
        val today = LocalDate.now()
        val tomorrow = today.plusDays(1)
        val todayKey = ScheduleDomain.localDateKey(today)
        val tomorrowKey = ScheduleDomain.localDateKey(tomorrow)

        val byDate = LinkedHashMap<String, MutableList<CourseOccurrence>>()
        for (c in visibleCourses) {
            val dk = c.dateKey.ifEmpty {
                ScheduleDomain.dateForWeekday(anchor, c.week, c.weekday)?.let { ScheduleDomain.localDateKey(it) }.orEmpty()
            }
            if (dk.isEmpty()) continue
            byDate.getOrPut(dk) { mutableListOf() }.add(c)
        }

        fun courseListToJson(list: List<CourseOccurrence>): JSONArray {
            val arr = JSONArray()
            for (c in list.sortedBy { it.startPeriod }) {
                val periodStr = if (c.startPeriod == c.endPeriod) "${c.startPeriod}节" else "${c.startPeriod}-${c.endPeriod}节"
                arr.put(
                    JSONObject()
                        .put("name", c.name)
                        .put("room", c.room)
                        .put("teacher", c.teacher)
                        .put("period", periodStr)
                        .put("startPeriod", c.startPeriod)
                        .put("endPeriod", c.endPeriod)
                        .put("startTime", ScheduleDomain.clockForPeriod(c.startPeriod, true))
                        .put("endTime", ScheduleDomain.clockForPeriod(c.endPeriod, false))
                )
            }
            return arr
        }

        val coursesByDateObj = JSONObject()
        val windowStart = today.minusDays(7)
        for (offset in 0L..42L) {
            val d = windowStart.plusDays(offset)
            val dk = ScheduleDomain.localDateKey(d)
            val list = byDate[dk]
            if (!list.isNullOrEmpty()) {
                coursesByDateObj.put(dk, courseListToJson(list))
            }
        }

        val pendingTasks = TaskDomain.sortTasks(tasks).filter { !it.done }
        val tasksArr = JSONArray()
        for (t in pendingTasks) {
            val cd = TaskDomain.taskCountdown(t)
            tasksArr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("dueDate", t.dueDate)
                    .put("dueTime", t.dueTime)
                    .put("dueAt", t.dueAt)
                    .put("badge", cd.label)
                    .put("level", cd.level)
            )
        }

        val todayWeek = ScheduleDomain.academicWeekForDate(today, anchor)
        val tomorrowWeek = ScheduleDomain.academicWeekForDate(tomorrow, anchor)
        val todayCoursesArr = courseListToJson(byDate[todayKey].orEmpty())
        val tomorrowCoursesArr = courseListToJson(byDate[tomorrowKey].orEmpty())

        val root = JSONObject()
            .put("dateKey", todayKey)
            .put("tomorrowDateKey", tomorrowKey)
            .put("courseHeader", if (todayCoursesArr.length() > 0) "今日 ${todayCoursesArr.length()} 节课" else "今日无课")
            .put("weekLabel", if (todayWeek != null && todayWeek > 0) "第 $todayWeek 周" else "广工课表")
            .put("tomorrowWeekLabel", if (tomorrowWeek != null && tomorrowWeek > 0) "第 $tomorrowWeek 周" else "广工课表")
            .put("courses", todayCoursesArr)
            .put("todayCourses", todayCoursesArr)
            .put("tomorrowCourses", tomorrowCoursesArr)
            .put("coursesByDate", coursesByDateObj)
            .put("tasks", tasksArr)
            .put("pendingCount", pendingTasks.size)

        if (anchor != null) {
            val anchorMon = anchor.monday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            root.put("anchorWeek", anchor.week)
            root.put("anchorMonday", ScheduleDomain.localDateKey(anchorMon))
        }
        return root.toString()
    }

    // ---- Serialization ----

    private fun serializeState(s: PersistedStoreState): JSONObject = JSONObject().apply {
        put("semester", s.semester)
        put("fetchedAt", s.fetchedAt ?: JSONObject.NULL)
        put("examFetchedAt", s.examFetchedAt ?: JSONObject.NULL)
        put("gradeFetchedAt", s.gradeFetchedAt ?: JSONObject.NULL)
        if (s.anchor != null) {
            put("anchor", JSONObject().put("week", s.anchor.week).put("monday", ScheduleDomain.localDateKey(s.anchor.monday)))
        }
        put("schoolCourses", JSONArray(s.schoolCourses.map(::courseToJson)))
        put("customCourseRules", JSONArray(s.customCourseRules.map(::ruleToJson)))
        put("hiddenSchoolEntries", JSONArray(s.hiddenSchoolEntries.map {
            JSONObject()
                .put("key", it.key)
                .put("courseName", it.courseName)
                .put("week", it.week)
                .put("weekday", it.weekday)
                .put("dateKey", it.dateKey)
                .put("periodLabel", it.periodLabel)
        }))
        put("officialExams", JSONArray(s.officialExams.map(::examToJson)))
        put("customExams", JSONArray(s.customExams.map(::examToJson)))
        put("tasks", JSONArray(s.tasks.map(::taskToJson)))
        put("grades", JSONArray(s.grades.map(::gradeToJson)))
        put("themeMode", s.themeMode.wire)
        put("weekendMode", s.weekendMode.wire)
        put("reminderSettings", JSONObject()
            .put("leadMinutes", s.reminderSettings.leadMinutes)
            .put("examLeadMinutes", s.reminderSettings.examLeadMinutes)
            .put("afterStartMinutes", s.reminderSettings.afterStartMinutes)
            .put("dailyReminderTime", s.reminderSettings.dailyReminderTime)
            .put("dailyDisplayMinutes", s.reminderSettings.dailyDisplayMinutes)
        )
        put("backgroundSettings", JSONObject()
            .put("type", s.backgroundSettings.type)
            .put("uri", s.backgroundSettings.uri)
            .put("scale", s.backgroundSettings.scale.toDouble())
            .put("offsetX", s.backgroundSettings.offsetX.toDouble())
            .put("offsetY", s.backgroundSettings.offsetY.toDouble())
            .put("uiOpacity", s.backgroundSettings.uiOpacity)
            .put("durationMs", s.backgroundSettings.durationMs)
            .put("displayName", s.backgroundSettings.displayName)
        )
        put("calendarSyncPrefs", JSONObject()
            .put("includeCourses", s.calendarSyncPrefs.includeCourses)
            .put("includeExams", s.calendarSyncPrefs.includeExams)
            .put("includeTasks", s.calendarSyncPrefs.includeTasks)
            .put("selectedCalendarId", s.calendarSyncPrefs.selectedCalendarId)
            .put("dedupNativeWhenCalendar", s.calendarSyncPrefs.dedupNativeWhenCalendar)
        )
        put("onboardingSeen", s.onboardingSeen)
    }

    private fun deserializeState(o: JSONObject): PersistedStoreState {
        val anchorObj = o.optJSONObject("anchor")
        val anchor = anchorObj?.let {
            val mon = ScheduleDomain.parseDateKey(it.optString("monday", ""))
            val wk = it.optInt("week", 0)
            if (mon != null && wk > 0) WeekAnchor(wk, mon) else null
        }

        val schoolCourses = jsonObjectList(o.optJSONArray("schoolCourses")).map(::jsonToCourse)
        val customRules = jsonObjectList(o.optJSONArray("customCourseRules")).map(::jsonToRule)
        val hiddenEntries = jsonObjectList(o.optJSONArray("hiddenSchoolEntries")).map {
            HiddenSchoolEntry(
                key = it.optString("key", ""),
                courseName = it.optString("courseName", ""),
                week = it.optInt("week", 0),
                weekday = it.optInt("weekday", 0),
                dateKey = it.optString("dateKey", ""),
                periodLabel = it.optString("periodLabel", ""),
            )
        }.filter { it.key.isNotEmpty() }

        val officialExams = ExamDomain.normalizeExams(jsonObjectList(o.optJSONArray("officialExams")))
        val customExams = ExamDomain.normalizeCustomExams(jsonObjectList(o.optJSONArray("customExams")))
        val tasks = TaskDomain.normalizeTasks(jsonObjectList(o.optJSONArray("tasks")).mapNotNull(::jsonToTask))
        val grades = GradeDomain.normalizeGrades(jsonObjectList(o.optJSONArray("grades")))

        val rem = o.optJSONObject("reminderSettings")
        val reminderSettings = if (rem != null) ReminderSettings(
            leadMinutes = rem.optInt("leadMinutes", 30).coerceIn(0, 60),
            examLeadMinutes = rem.optInt("examLeadMinutes", 30).coerceIn(0, 60),
            afterStartMinutes = rem.optInt("afterStartMinutes", 5).coerceIn(0, 15),
            dailyReminderTime = rem.optString("dailyReminderTime", "18:00"),
            dailyDisplayMinutes = rem.optInt("dailyDisplayMinutes", 10).coerceIn(1, 30),
        ) else ReminderSettings()

        val bg = o.optJSONObject("backgroundSettings")
        val backgroundSettings = if (bg != null) BackgroundSettings(
            type = bg.optString("type", "default"),
            uri = bg.optString("uri", ""),
            scale = bg.optDouble("scale", 100.0).toFloat().coerceIn(100f, 250f),
            offsetX = bg.optDouble("offsetX", 0.0).toFloat().coerceIn(-100f, 100f),
            offsetY = bg.optDouble("offsetY", 0.0).toFloat().coerceIn(-100f, 100f),
            uiOpacity = bg.optInt("uiOpacity", 70).coerceIn(0, 100),
            durationMs = bg.optLong("durationMs", 0L),
            displayName = bg.optString("displayName", ""),
        ) else BackgroundSettings()

        val cal = o.optJSONObject("calendarSyncPrefs")
        val calPrefs = if (cal != null) CalendarSyncPrefs(
            includeCourses = cal.optBoolean("includeCourses", true),
            includeExams = cal.optBoolean("includeExams", true),
            includeTasks = cal.optBoolean("includeTasks", true),
            selectedCalendarId = cal.optLong("selectedCalendarId", -1L),
            dedupNativeWhenCalendar = cal.optBoolean("dedupNativeWhenCalendar", true),
        ) else CalendarSyncPrefs()

        return PersistedStoreState(
            semester = o.optString("semester", "").ifBlank { ScheduleDomain.detectDefaultSemester() },
            schoolCourses = schoolCourses,
            customCourseRules = customRules,
            hiddenSchoolEntries = hiddenEntries,
            anchor = anchor,
            fetchedAt = if (o.isNull("fetchedAt")) null else o.optLong("fetchedAt", 0L).takeIf { it > 0L },
            officialExams = officialExams,
            customExams = customExams,
            examFetchedAt = if (o.isNull("examFetchedAt")) null else o.optLong("examFetchedAt", 0L).takeIf { it > 0L },
            tasks = tasks,
            grades = grades,
            gradeFetchedAt = if (o.isNull("gradeFetchedAt")) null else o.optLong("gradeFetchedAt", 0L).takeIf { it > 0L },
            themeMode = ThemeMode.fromWire(o.optString("themeMode", "system")),
            weekendMode = WeekendMode.fromWire(o.optString("weekendMode", "auto")),
            reminderSettings = reminderSettings,
            backgroundSettings = backgroundSettings,
            calendarSyncPrefs = calPrefs,
            onboardingSeen = o.optBoolean("onboardingSeen", schoolCourses.isNotEmpty() || !o.isNull("fetchedAt")),
        )
    }

    private fun jsonObjectList(arr: JSONArray?): List<JSONObject> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(it) }
        }
    }

    private fun courseToJson(c: CourseOccurrence) = JSONObject().apply {
        put("id", c.id)
        put("name", c.name)
        put("teacher", c.teacher)
        put("weekday", c.weekday)
        put("periods", JSONArray(c.periods))
        put("startPeriod", c.startPeriod)
        put("endPeriod", c.endPeriod)
        put("week", c.week)
        put("room", c.room)
        put("classes", c.classes)
        put("teachingType", c.teachingType)
        put("content", c.content)
        put("source", c.source)
        put("dateKey", c.dateKey)
    }

    private fun jsonToCourse(o: JSONObject): CourseOccurrence {
        val pArr = o.optJSONArray("periods")
        val periods = buildList {
            if (pArr != null) for (i in 0 until pArr.length()) add(pArr.optInt(i))
        }.filter { it in 1..12 }.sorted()
        return CourseOccurrence(
            id = o.optString("id", ""),
            name = o.optString("name", "未命名课程"),
            teacher = o.optString("teacher", ""),
            weekday = o.optInt("weekday", 0),
            periods = periods,
            startPeriod = periods.firstOrNull() ?: o.optInt("startPeriod", 0),
            endPeriod = periods.lastOrNull() ?: o.optInt("endPeriod", 0),
            week = o.optInt("week", 0),
            room = o.optString("room", ""),
            classes = o.optString("classes", ""),
            teachingType = o.optString("teachingType", ""),
            content = o.optString("content", ""),
            source = o.optString("source", "school"),
            dateKey = o.optString("dateKey", ""),
        )
    }

    private fun ruleToJson(r: CustomCourseRule) = JSONObject().apply {
        put("id", r.id)
        put("name", r.name)
        put("teacher", r.teacher)
        put("room", r.room)
        put("startDate", r.startDate)
        put("endDate", r.endDate)
        put("repeat", r.repeat)
        put("startPeriod", r.startPeriod)
        put("endPeriod", r.endPeriod)
        put("note", r.note)
        put("excludedDates", JSONArray(r.excludedDates))
    }

    private fun jsonToRule(o: JSONObject): CustomCourseRule {
        val exArr = o.optJSONArray("excludedDates")
        val excluded = buildList {
            if (exArr != null) for (i in 0 until exArr.length()) exArr.optString(i).takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        return CustomCourseRule(
            id = o.optString("id", ""),
            name = o.optString("name", ""),
            teacher = o.optString("teacher", ""),
            room = o.optString("room", ""),
            startDate = o.optString("startDate", ""),
            endDate = o.optString("endDate", ""),
            repeat = o.optBoolean("repeat", false),
            startPeriod = o.optInt("startPeriod", 1),
            endPeriod = o.optInt("endPeriod", 2),
            note = o.optString("note", ""),
            excludedDates = excluded,
        )
    }

    private fun examToJson(e: ExamRecord) = JSONObject().apply {
        put("id", e.id)
        put("course", e.course)
        put("date", e.date)
        put("time", e.time)
        put("location", e.location)
        put("teachers", e.teachers)
        put("campus", e.campus)
        put("form", e.form)
        put("week", e.week)
        put("weekday", e.weekday)
        put("periods", e.periods)
        put("paperNo", e.paperNo)
        put("arrangementType", e.arrangementType)
        put("category", e.category)
        put("source", e.source)
        if (e.createdAt != null) put("createdAt", e.createdAt)
    }

    private fun taskToJson(t: TaskRecord) = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("course", t.course)
        put("dueDate", t.dueDate)
        put("dueTime", t.dueTime)
        put("dueAt", t.dueAt)
        put("note", t.note)
        put("milestones", JSONArray(t.milestones))
        put("done", t.done)
        if (t.doneAt != null) put("doneAt", t.doneAt)
        put("pinnedToIsland", t.pinnedToIsland)
        put("createdAt", t.createdAt)
        put("updatedAt", t.updatedAt)
    }

    private fun jsonToTask(o: JSONObject): TaskRecord? {
        val mArr = o.optJSONArray("milestones")
        val milestones = if (mArr != null) {
            buildList<String> { for (i in 0 until mArr.length()) add(mArr.optString(i)) }
        } else null
        return TaskDomain.createTaskRecord(
            id = o.optString("id", ""),
            title = o.optString("title", ""),
            course = o.optString("course", ""),
            dueDate = o.optString("dueDate", ""),
            dueTime = o.optString("dueTime", "23:59"),
            note = o.optString("note", ""),
            milestones = milestones,
            done = o.optBoolean("done", false),
            doneAt = if (o.isNull("doneAt")) null else o.optLong("doneAt", 0L).takeIf { it > 0L },
            pinnedToIsland = o.optBoolean("pinnedToIsland", false),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
        )
    }

    private fun gradeToJson(g: GradeRecord) = JSONObject().apply {
        put("course", g.course)
        put("courseCode", g.courseCode)
        put("score", g.score)
        put("scoreSource", g.scoreSource)
        put("gpaText", g.gpaText)
        put("gpaEstimated", g.gpaEstimated)
        put("creditText", g.creditText)
        put("hours", g.hours)
        put("termCode", g.termCode)
        put("termName", g.termName)
        put("studyMode", g.studyMode)
        put("courseCategory", g.courseCategory)
        put("courseType", g.courseType)
        put("assessmentType", g.assessmentType)
        put("gradeMethod", g.gradeMethod)
        put("effective", g.effective)
        put("scoreCode", g.scoreCode)
        put("scoreNote", g.scoreNote)
        put("note", g.note)
        put("teacher", g.teacher)
        put("publishedAt", g.publishedAt)
        put("splits", JSONArray(g.splits.map { sp: GradeSplit ->
            JSONObject()
                .put("key", sp.key)
                .put("label", sp.label)
                .put("score", sp.score)
                .put("ratio", sp.ratio ?: JSONObject.NULL)
        }))
    }
}
