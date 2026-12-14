package edu.gdut.schedule.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import edu.gdut.schedule.AppUpdateInfo
import edu.gdut.schedule.CalendarSyncStatusSnapshot
import edu.gdut.schedule.FocusStatusSnapshot
import edu.gdut.schedule.NativeBridge
import edu.gdut.schedule.WidgetAppearanceSnapshot
import edu.gdut.schedule.data.BackgroundMediaManager
import edu.gdut.schedule.data.GdutEduClient
import edu.gdut.schedule.data.PersistedStoreState
import edu.gdut.schedule.data.ScheduleRepository
import edu.gdut.schedule.domain.BackgroundSettings
import edu.gdut.schedule.domain.CalendarSyncPrefs
import edu.gdut.schedule.domain.CourseOccurrence
import edu.gdut.schedule.domain.CustomCourseRule
import edu.gdut.schedule.domain.ExamDomain
import edu.gdut.schedule.domain.ExamRecord
import edu.gdut.schedule.domain.GradeDomain
import edu.gdut.schedule.domain.GradeNatureFilter
import edu.gdut.schedule.domain.GradeRecord
import edu.gdut.schedule.domain.GradeSortOrder
import edu.gdut.schedule.domain.GradeSummary
import edu.gdut.schedule.domain.HiddenSchoolEntry
import edu.gdut.schedule.domain.ReminderSettings
import edu.gdut.schedule.domain.ScheduleDomain
import edu.gdut.schedule.domain.SyncDiffSummary
import edu.gdut.schedule.domain.TaskDomain
import edu.gdut.schedule.domain.TaskRecord
import edu.gdut.schedule.domain.ThemeMode
import edu.gdut.schedule.domain.WeekendMode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class MainTab(val title: String) {
    SCHEDULE("课表"),
    AGENDA("日程"),
    GRADES("成绩"),
    PERSONALIZE("外观"),
    MINE("我的"),
}

enum class AgendaSubTab { EXAMS, TASKS }

@Immutable
data class AppUiState(
    val loaded: Boolean = false,
    val store: PersistedStoreState = PersistedStoreState(),
    val hasCustomBackground: Boolean = false,
    val selectedTab: MainTab = MainTab.SCHEDULE,
    val agendaSubTab: AgendaSubTab = AgendaSubTab.EXAMS,
    val currentWeek: Int = 1,
    val selectedWeek: Int = 1,
    val availableWeeks: List<Int> = (1..20).toList(),
    val visibleCourses: List<CourseOccurrence> = emptyList(),
    val mergedExams: List<ExamRecord> = emptyList(),
    val sortedTasks: List<TaskRecord> = emptyList(),
    val gradeFilter: GradeNatureFilter = GradeNatureFilter.ALL,
    val gradeSort: GradeSortOrder = GradeSortOrder.DEFAULT,
    val gradeSummary: GradeSummary = GradeDomain.summarizeGradeData(emptyList()),
    val authenticated: Boolean = false,
    val isSyncing: Boolean = false,
    val syncError: String = "",
    val toastMessage: String? = null,
    val syncDiff: SyncDiffSummary? = null,
    val focusStatus: FocusStatusSnapshot = FocusStatusSnapshot(),
    val calendarStatus: CalendarSyncStatusSnapshot = CalendarSyncStatusSnapshot(),
    val calendarSyncing: Boolean = false,
    val widgetAppearance: WidgetAppearanceSnapshot = WidgetAppearanceSnapshot(),
    val updateChecking: Boolean = false,
    val updateInfo: AppUpdateInfo? = null,
    val updateDownloading: Boolean = false,
    val updateProgress: Int = 0,
    val updateStatusText: String = "",
    val updateReadyToInstall: Boolean = false,
    val needLoginEvent: Int = 0,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val repository = ScheduleRepository(appContext)
    private val _uiState = MutableStateFlow(AppUiState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    private var activeUpdateCancel: AtomicBoolean? = null

    init {
        GdutEduClient.init(appContext)
        viewModelScope.launch {
            val loaded = repository.load()
            val authed = GdutEduClient.hasSessionCookie()
            applyStoreState(loaded, authenticated = authed, loadedFlag = true, resetWeek = true)
            refreshNativeSnapshots()
            NativeBridge.cleanupStaleUpdateApk(appContext)
            checkForUpdate(silent = true)
        }
    }

    fun dismissOnboarding() {
        mutateVisualPref { it.copy(onboardingSeen = true) }
    }

    fun onLoginSucceeded(cookieHeader: String?) {
        if (!cookieHeader.isNullOrBlank()) {
            GdutEduClient.setSessionCookie(cookieHeader)
            _uiState.update { it.copy(authenticated = true, syncError = "") }
        }
        if (!_uiState.value.store.onboardingSeen) {
            mutateVisualPref { it.copy(onboardingSeen = true) }
        }
        syncAll(promptLoginIfExpired = false)
    }

    fun switchSemester(semester: String) {
        if (!Regex("""^\d{6}$""").matches(semester)) return
        if (semester == _uiState.value.store.semester && _uiState.value.visibleCourses.isNotEmpty()) {
            showToast("当前已在 ${ScheduleDomain.semesterDisplayLabel(semester)}")
            return
        }
        syncAll(promptLoginIfExpired = true, requestedSemester = semester)
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == MainTab.MINE || tab == MainTab.PERSONALIZE) {
            viewModelScope.launch { refreshNativeSnapshots() }
        }
    }

    fun selectAgendaSubTab(sub: AgendaSubTab) {
        _uiState.update { it.copy(agendaSubTab = sub) }
    }

    fun openExamFromSchedule() {
        _uiState.update { it.copy(selectedTab = MainTab.AGENDA, agendaSubTab = AgendaSubTab.EXAMS) }
    }

    fun openTasksFromSchedule() {
        _uiState.update { it.copy(selectedTab = MainTab.AGENDA, agendaSubTab = AgendaSubTab.TASKS) }
    }

    fun selectWeek(week: Int) {
        val weeks = _uiState.value.availableWeeks
        if (weeks.isEmpty()) return
        val clamped = week.coerceIn(weeks.first(), weeks.last())
        _uiState.update { it.copy(selectedWeek = clamped) }
    }

    fun stepWeek(delta: Int) {
        val state = _uiState.value
        val idx = state.availableWeeks.indexOf(state.selectedWeek)
        if (idx < 0) return
        val nextIdx = (idx + delta).coerceIn(0, state.availableWeeks.lastIndex)
        _uiState.update { it.copy(selectedWeek = state.availableWeeks[nextIdx]) }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
        viewModelScope.launch {
            delay(2600)
            _uiState.update { current ->
                if (current.toastMessage == message) current.copy(toastMessage = null) else current
            }
        }
    }

    fun dismissSyncDiff() {
        _uiState.update { it.copy(syncDiff = null) }
    }

    fun onAppResume() {
        viewModelScope.launch {
            val completedIds = NativeBridge.consumeCompletedWidgetTaskIds(appContext)
            if (completedIds.isNotEmpty()) {
                val idSet = completedIds.toSet()
                val now = System.currentTimeMillis()
                mutateStore { st ->
                    st.copy(
                        tasks = st.tasks.map { t ->
                            if (t.id in idSet && !t.done) t.copy(done = true, doneAt = now, pinnedToIsland = false, updatedAt = now)
                            else t
                        }
                    )
                }
            }
            refreshNativeSnapshots()
            NativeBridge.restoreFocusIfDue(appContext)
        }
    }

    suspend fun refreshNativeSnapshots() {
        val focus = NativeBridge.getFocusStatus(appContext)
        val cal = NativeBridge.getCalendarStatus(appContext)
        val widget = NativeBridge.getWidgetAppearance(appContext)
        val authed = GdutEduClient.hasSessionCookie()
        _uiState.update {
            it.copy(
                focusStatus = focus,
                calendarStatus = cal,
                widgetAppearance = widget,
                authenticated = authed,
            )
        }
    }

    /**
     * Full sync after login or manual refresh.
     * Fixes the original v3.0.3.1 cross-semester race: resolves timetable + semester transition
     * and merges official exams atomically in one commit so newly fetched exams are never wiped.
     */
    fun syncAll(promptLoginIfExpired: Boolean = true, requestedSemester: String? = null) {
        if (_uiState.value.isSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, syncError = "") }
            val currentStore = _uiState.value.store
            val targetSemester = requestedSemester?.takeIf { Regex("""^\d{6}$""").matches(it) }
                ?: currentStore.semester.takeIf { Regex("""^\d{6}$""").matches(it) }
                ?: ScheduleDomain.detectDefaultSemester()
            val prevExamKeys = currentStore.officialExams.map { "${it.course}|${it.date}|${it.time}" }.toSet()
            val prevGradeKeys = currentStore.grades.map { "${it.termCode}|${it.course}|${it.score}" }.toSet()
            val hadPreviousExams = currentStore.examFetchedAt != null
            val hadPreviousGrades = currentStore.gradeFetchedAt != null

            try {
                val (timetableRes, examsRes, gradesRes) = coroutineScope {
                    val tDef = async { runCatching { GdutEduClient.fetchTimetable(targetSemester) } }
                    val eDef = async { runCatching { GdutEduClient.fetchExams(targetSemester) } }
                    val gDef = async { runCatching { GdutEduClient.fetchGrades() } }
                    Triple(tDef.await(), eDef.await(), gDef.await())
                }

                val authError = listOfNotNull(timetableRes.exceptionOrNull(), examsRes.exceptionOrNull(), gradesRes.exceptionOrNull())
                    .firstOrNull { e ->
                        val msg = e.message.orEmpty()
                        msg.contains("登录") || msg.contains("过期") || msg.contains("认证")
                    }
                if (authError != null) {
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            authenticated = false,
                            syncError = authError.message ?: GdutEduClient.SESSION_EXPIRED_MESSAGE,
                            needLoginEvent = if (promptLoginIfExpired) it.needLoginEvent + 1 else it.needLoginEvent,
                        )
                    }
                    return@launch
                }

                val now = System.currentTimeMillis()
                var next = currentStore
                val tt = timetableRes.getOrNull()
                if (tt != null) {
                    val semesterChanged = currentStore.semester.isNotEmpty() && currentStore.semester != tt.semester
                    next = next.copy(
                        semester = tt.semester,
                        schoolCourses = tt.courses,
                        anchor = tt.anchor ?: next.anchor,
                        fetchedAt = now,
                        hiddenSchoolEntries = if (semesterChanged) emptyList() else next.hiddenSchoolEntries,
                        officialExams = if (semesterChanged) emptyList() else next.officialExams,
                    )
                }

                val fetchedExams = examsRes.getOrNull()
                if (fetchedExams != null) {
                    next = next.copy(officialExams = fetchedExams, examFetchedAt = now)
                }
                val fetchedGrades = gradesRes.getOrNull()
                if (fetchedGrades != null) {
                    next = next.copy(grades = fetchedGrades, gradeFetchedAt = now)
                }

                val addedExams = if (hadPreviousExams && fetchedExams != null) {
                    fetchedExams.filter { "${it.course}|${it.date}|${it.time}" !in prevExamKeys }
                } else emptyList()
                val addedGrades = if (hadPreviousGrades && fetchedGrades != null) {
                    fetchedGrades.filter { "${it.termCode}|${it.course}|${it.score}" !in prevGradeKeys }
                } else emptyList()

                repository.save(next)
                repository.pushDerivedToNative(next, next.calendarSyncPrefs.dedupNativeWhenCalendar)
                applyStoreState(next, authenticated = true, resetWeek = tt != null)
                if (next.calendarSyncPrefs.selectedCalendarId >= 0L || _uiState.value.calendarStatus.autoSyncEnabled) {
                    autoSyncCalendarIfEnabled(next)
                }

                val diff = SyncDiffSummary(addedExams, addedGrades)
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        syncError = timetableRes.exceptionOrNull()?.message.orEmpty(),
                        syncDiff = if (diff.hasChanges) diff else null,
                    )
                }
                showToast("课表、日程与成绩已同步")
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSyncing = false,
                        syncError = e.message ?: "同步失败，请稍后重试",
                    )
                }
                showToast(e.message ?: "同步失败")
            }
        }
    }

    fun setWeekendMode(mode: WeekendMode) = mutateVisualPref { it.copy(weekendMode = mode) }
    fun setThemeMode(mode: ThemeMode) = mutateVisualPref { it.copy(themeMode = mode) }

    fun setGradeFilter(filter: GradeNatureFilter) {
        _uiState.update { st ->
            val filtered = GradeDomain.filterGradesByNature(st.store.grades, filter)
            st.copy(gradeFilter = filter, gradeSummary = GradeDomain.summarizeGradeData(filtered))
        }
    }

    fun setGradeSort(sort: GradeSortOrder) {
        _uiState.update { it.copy(gradeSort = sort) }
    }

    // ---- Custom Schedule & Hidden School Courses ----

    fun saveCustomCourseRule(rule: CustomCourseRule) {
        val normalized = if (rule.id.isBlank()) rule.copy(id = "custom-${UUID.randomUUID().toString().take(8)}") else rule
        mutateStore { st ->
            val updated = st.customCourseRules.filterNot { it.id == normalized.id } + normalized
            st.copy(customCourseRules = updated)
        }
        showToast("已保存自定义课程")
    }

    fun deleteCustomCourseRule(ruleId: String) {
        mutateStore { st ->
            st.copy(customCourseRules = st.customCourseRules.filterNot { it.id == ruleId })
        }
        showToast("已删除自定义课程规则")
    }

    fun excludeCustomCourseDate(ruleId: String, dateKey: String) {
        mutateStore { st ->
            st.copy(
                customCourseRules = st.customCourseRules.map { rule ->
                    if (rule.id == ruleId) rule.copy(excludedDates = (rule.excludedDates + dateKey).distinct())
                    else rule
                }
            )
        }
        showToast("已跳过该次自定义课程")
    }

    fun hideSchoolCourseOccurrence(course: CourseOccurrence) {
        val key = course.schoolOccurrenceKey.ifEmpty { ScheduleDomain.schoolOccurrenceKey(course) }
        val entry = HiddenSchoolEntry(
            key = key,
            courseName = course.name,
            week = course.week,
            weekday = course.weekday,
            dateKey = course.dateKey,
            periodLabel = ScheduleDomain.formatCourseTime(course),
        )
        mutateStore { st ->
            if (st.hiddenSchoolEntries.any { it.key == key }) st
            else st.copy(hiddenSchoolEntries = st.hiddenSchoolEntries + entry)
        }
        showToast("已隐藏该节学校课程")
    }

    fun restoreHiddenSchoolEntry(key: String) {
        mutateStore { st ->
            st.copy(hiddenSchoolEntries = st.hiddenSchoolEntries.filterNot { it.key == key })
        }
        showToast("已恢复课程")
    }

    fun restoreAllHiddenSchoolEntries() {
        mutateStore { st -> st.copy(hiddenSchoolEntries = emptyList()) }
        showToast("已恢复全部隐藏课程")
    }

    /**
     * Atomically reschedules a single course occurrence (school or custom) to a new date/period/room:
     * - School course: hides the original occurrence and adds a one-off custom rule at the target slot.
     * - Recurring custom rule: excludes the original date and adds a one-off custom rule at the target slot.
     * - One-off custom rule: updates the rule in place to the target date/period/room.
     */
    fun rescheduleCourse(
        original: CourseOccurrence,
        newDate: String,
        newStartPeriod: Int,
        newEndPeriod: Int,
        newRoom: String,
        newNote: String,
    ) {
        val sp = newStartPeriod.coerceIn(1, 12)
        val ep = newEndPeriod.coerceIn(sp, 12)
        val trimmedDate = newDate.trim()
        if (ScheduleDomain.parseDateKey(trimmedDate) == null) {
            showToast("目标日期格式无效")
            return
        }
        val originLabel = buildString {
            append("调课自 ")
            if (original.dateKey.isNotEmpty()) append(original.dateKey).append(' ')
            append("第").append(original.startPeriod)
            if (original.endPeriod > original.startPeriod) append('-').append(original.endPeriod)
            append("节")
        }
        val finalNote = listOf(newNote.trim(), originLabel).filter { it.isNotEmpty() }.distinct().joinToString(" · ")

        mutateStore { st ->
            if (original.source == "school") {
                val key = original.schoolOccurrenceKey.ifEmpty { ScheduleDomain.schoolOccurrenceKey(original) }
                val hiddenEntry = HiddenSchoolEntry(
                    key = key,
                    courseName = original.name,
                    week = original.week,
                    weekday = original.weekday,
                    dateKey = original.dateKey,
                    periodLabel = ScheduleDomain.formatCourseTime(original),
                )
                val nextHidden = if (st.hiddenSchoolEntries.any { it.key == key }) st.hiddenSchoolEntries
                else st.hiddenSchoolEntries + hiddenEntry
                val newRule = CustomCourseRule(
                    id = "reschedule-${UUID.randomUUID().toString().take(8)}",
                    name = original.name,
                    teacher = original.teacher,
                    room = newRoom.trim(),
                    startDate = trimmedDate,
                    endDate = trimmedDate,
                    repeat = false,
                    startPeriod = sp,
                    endPeriod = ep,
                    note = finalNote,
                )
                st.copy(
                    hiddenSchoolEntries = nextHidden,
                    customCourseRules = st.customCourseRules + newRule,
                )
            } else {
                val ruleId = original.customRuleId.orEmpty()
                if (original.recurring && original.dateKey.isNotEmpty()) {
                    val updatedRules = st.customCourseRules.map { r ->
                        if (r.id == ruleId) r.copy(excludedDates = (r.excludedDates + original.dateKey).distinct())
                        else r
                    }
                    val movedRule = CustomCourseRule(
                        id = "reschedule-${UUID.randomUUID().toString().take(8)}",
                        name = original.name,
                        teacher = original.teacher,
                        room = newRoom.trim(),
                        startDate = trimmedDate,
                        endDate = trimmedDate,
                        repeat = false,
                        startPeriod = sp,
                        endPeriod = ep,
                        note = finalNote,
                    )
                    st.copy(customCourseRules = updatedRules + movedRule)
                } else {
                    val updatedRules = st.customCourseRules.map { r ->
                        if (r.id == ruleId) r.copy(
                            startDate = trimmedDate,
                            endDate = trimmedDate,
                            room = newRoom.trim(),
                            startPeriod = sp,
                            endPeriod = ep,
                            note = finalNote,
                        ) else r
                    }
                    st.copy(customCourseRules = updatedRules)
                }
            }
        }
        showToast("已调课至 $trimmedDate 第${sp}-${ep}节")
    }

    // ---- Custom Exams ----

    fun saveCustomExam(exam: ExamRecord) {
        val withId = if (exam.id.isBlank()) {
            exam.copy(id = "custom-exam-${UUID.randomUUID().toString().take(8)}", source = "custom", createdAt = System.currentTimeMillis())
        } else exam.copy(source = "custom")
        val normalized = ExamDomain.normalizeExamRecord(withId, forcedSource = "custom")
        mutateStore { st ->
            val list = st.customExams.filterNot { it.id == normalized.id } + normalized
            st.copy(customExams = ExamDomain.sortExams(list))
        }
        showToast("已保存考试安排")
    }

    fun deleteCustomExam(id: String) {
        mutateStore { st -> st.copy(customExams = st.customExams.filterNot { it.id == id }) }
        showToast("已删除自定义考试")
    }

    // ---- DDL Tasks ----

    fun saveTask(
        id: String?,
        title: String,
        course: String,
        dueDate: String,
        dueTime: String,
        note: String,
        milestones: List<String>,
    ) {
        val existing = id?.let { target -> _uiState.value.store.tasks.firstOrNull { it.id == target } }
        val created = TaskDomain.createTaskRecord(
            id = existing?.id ?: id,
            title = title,
            course = course,
            dueDate = dueDate,
            dueTime = dueTime,
            note = note,
            milestones = milestones,
            done = existing?.done ?: false,
            doneAt = existing?.doneAt,
            pinnedToIsland = existing?.pinnedToIsland ?: false,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        ) ?: run {
            showToast("请填写事项名称和有效截止日期")
            return
        }
        mutateStore { st ->
            st.copy(tasks = st.tasks.filterNot { it.id == created.id } + created)
        }
        showToast("已保存 DDL 事项")
    }

    fun toggleTaskDone(taskId: String) {
        val now = System.currentTimeMillis()
        var newlyDone = false
        mutateStore { st ->
            st.copy(
                tasks = st.tasks.map { t ->
                    if (t.id == taskId) {
                        val nextDone = !t.done
                        newlyDone = nextDone
                        t.copy(
                            done = nextDone,
                            doneAt = if (nextDone) now else null,
                            pinnedToIsland = if (nextDone) false else t.pinnedToIsland,
                            updatedAt = now,
                        )
                    } else t
                }
            )
        }
        if (newlyDone) {
            viewModelScope.launch {
                NativeBridge.unpinTaskFromIsland(appContext, taskId)
                NativeBridge.deleteSyncedCalendarTask(appContext, taskId)
            }
        }
    }

    fun deleteTask(taskId: String) {
        mutateStore { st -> st.copy(tasks = st.tasks.filterNot { it.id == taskId }) }
        viewModelScope.launch {
            NativeBridge.unpinTaskFromIsland(appContext, taskId)
            NativeBridge.deleteSyncedCalendarTask(appContext, taskId)
        }
        showToast("已删除事项")
    }

    fun togglePinTaskToIsland(taskId: String) {
        val task = _uiState.value.store.tasks.firstOrNull { it.id == taskId } ?: return
        if (task.done) return
        val nextPin = !task.pinnedToIsland
        mutateStore { st ->
            st.copy(
                tasks = st.tasks.map { t ->
                    when {
                        t.id == taskId -> t.copy(pinnedToIsland = nextPin, updatedAt = System.currentTimeMillis())
                        nextPin && t.pinnedToIsland -> t.copy(pinnedToIsland = false)
                        else -> t
                    }
                }
            )
        }
        viewModelScope.launch {
            if (nextPin) {
                TaskDomain.buildPinnedTaskIslandPayload(task)?.let { payload ->
                    NativeBridge.pinTaskToIsland(appContext, payload)
                    showToast("已置顶上岛盯办")
                }
            } else {
                NativeBridge.unpinTaskFromIsland(appContext, taskId)
                showToast("已取消上岛盯办")
            }
        }
    }

    // ---- Personalize & Widgets ----

    fun updateReminderSettings(settings: ReminderSettings) {
        mutateStore { it.copy(reminderSettings = settings) }
    }

    fun importAppBackground(uri: Uri) {
        viewModelScope.launch {
            try {
                val imported = BackgroundMediaManager.importAppBackground(appContext, uri)
                mutateVisualPref { st ->
                    st.copy(
                        backgroundSettings = st.backgroundSettings.copy(
                            type = imported.mediaType,
                            uri = imported.filePath,
                            scale = 100f,
                            offsetX = 0f,
                            offsetY = 0f,
                            durationMs = imported.durationMs,
                            displayName = imported.displayName,
                        )
                    )
                }
                showToast("已设置自定义${if (imported.mediaType == "video") "视频" else "图片"}背景")
            } catch (e: Exception) {
                showToast(e.message ?: "背景导入失败")
            }
        }
    }

    fun previewBackgroundSettings(transform: (BackgroundSettings) -> BackgroundSettings) {
        _uiState.update { cur ->
            val nextBg = transform(cur.store.backgroundSettings)
            cur.copy(store = cur.store.copy(backgroundSettings = nextBg))
        }
    }

    fun commitBackgroundSettings() {
        val snapshot = _uiState.value.store
        viewModelScope.launch { repository.save(snapshot) }
    }

    fun updateBackgroundSettings(transform: (BackgroundSettings) -> BackgroundSettings) {
        mutateVisualPref { st -> st.copy(backgroundSettings = transform(st.backgroundSettings)) }
    }

    fun resetAppBackground() {
        viewModelScope.launch {
            BackgroundMediaManager.clearAppBackgroundFiles(appContext)
            mutateVisualPref { st ->
                st.copy(backgroundSettings = BackgroundSettings(uiOpacity = st.backgroundSettings.uiOpacity))
            }
            showToast("已恢复默认背景")
        }
    }

    fun importWidgetBackground(uri: Uri) {
        viewModelScope.launch {
            try {
                BackgroundMediaManager.importWidgetBackground(appContext, uri)
                refreshNativeSnapshots()
                showToast("7 款桌面小组件背景已更新")
            } catch (e: Exception) {
                showToast(e.message ?: "小组件图片导入失败")
            }
        }
    }

    fun updateWidgetAppearance(opacity: Int, scrimAlpha: Int, scale: Int, offsetX: Int, offsetY: Int) {
        viewModelScope.launch {
            BackgroundMediaManager.updateWidgetAppearance(appContext, opacity, scrimAlpha, scale, offsetX, offsetY)
            refreshNativeSnapshots()
        }
    }

    fun clearWidgetBackground() {
        viewModelScope.launch {
            BackgroundMediaManager.clearWidgetBackground(appContext)
            refreshNativeSnapshots()
            showToast("已清除小组件背景图")
        }
    }

    // ---- Calendar Sync & ICS ----

    fun updateCalendarPrefs(transform: (CalendarSyncPrefs) -> CalendarSyncPrefs) {
        mutateStore { st -> st.copy(calendarSyncPrefs = transform(st.calendarSyncPrefs)) }
    }

    fun syncToSystemCalendar(autoSync: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(calendarSyncing = true) }
            try {
                val st = _uiState.value
                val prefs = st.store.calendarSyncPrefs
                val firstMonday = st.store.anchor?.let { it.monday.minusWeeks((it.week - 1).toLong()) }
                    ?: ScheduleDomain.fallbackSemesterStartMonday(st.store.semester)
                val events = ScheduleDomain.buildCalendarSyncEvents(
                    courses = st.visibleCourses,
                    exams = st.mergedExams,
                    tasks = st.store.tasks,
                    firstWeekMonday = firstMonday,
                    includeCourses = prefs.includeCourses,
                    includeExams = prefs.includeExams,
                    includeTasks = prefs.includeTasks,
                    courseLeadMinutes = st.store.reminderSettings.leadMinutes,
                    examLeadMinutes = st.store.reminderSettings.examLeadMinutes,
                )
                val status = NativeBridge.syncCalendarEvents(appContext, events, prefs.selectedCalendarId, autoSync)
                _uiState.update { it.copy(calendarStatus = status, calendarSyncing = false) }
                repository.pushDerivedToNative(st.store, st.store.calendarSyncPrefs.dedupNativeWhenCalendar)
                if (status.error.isNotEmpty()) showToast(status.error)
                else showToast("已同步 ${status.syncedCourseCount} 节课程 / ${status.syncedExamCount} 场考试 / ${status.syncedTaskCount} 项 DDL")
            } catch (e: Exception) {
                _uiState.update { it.copy(calendarSyncing = false) }
                showToast(e.message ?: "日历同步失败")
            }
        }
    }

    fun clearSystemCalendar() {
        viewModelScope.launch {
            _uiState.update { it.copy(calendarSyncing = true) }
            val status = NativeBridge.clearCalendarEvents(appContext)
            _uiState.update { it.copy(calendarStatus = status, calendarSyncing = false) }
            val st = _uiState.value.store
            repository.pushDerivedToNative(st, st.calendarSyncPrefs.dedupNativeWhenCalendar)
            showToast(if (status.error.isNotEmpty()) status.error else "已清除同步到系统日历的日程")
        }
    }

    fun buildIcsContent(): String {
        val st = _uiState.value
        val firstMonday = st.store.anchor?.let { it.monday.minusWeeks((it.week - 1).toLong()) }
            ?: ScheduleDomain.fallbackSemesterStartMonday(st.store.semester)
        return ScheduleDomain.toIcs(
            courses = st.visibleCourses,
            firstWeekMonday = firstMonday,
            exams = st.mergedExams,
            tasks = st.store.tasks,
            courseLeadMinutes = st.store.reminderSettings.leadMinutes,
            examLeadMinutes = st.store.reminderSettings.examLeadMinutes,
            includeAlarms = true,
        )
    }

    // ---- In-App Updater ----

    fun checkForUpdate(silent: Boolean = false) {
        if (_uiState.value.updateChecking) return
        viewModelScope.launch {
            _uiState.update { it.copy(updateChecking = true) }
            val info = NativeBridge.checkAppUpdate(appContext)
            _uiState.update { it.copy(updateChecking = false, updateInfo = info) }
            if (!silent) {
                when {
                    !info.ok -> showToast(info.error.ifEmpty { "检查更新失败" })
                    info.hasUpdate -> showToast("发现新版本 v${info.latestVersionName}")
                    else -> showToast("当前已是最新版本")
                }
            }
        }
    }

    fun startUpdateDownload() {
        val info = _uiState.value.updateInfo ?: return
        if (_uiState.value.updateDownloading) return
        val cancelFlag = AtomicBoolean(false)
        activeUpdateCancel = cancelFlag
        viewModelScope.launch {
            _uiState.update {
                it.copy(updateDownloading = true, updateProgress = 0, updateStatusText = "正在连接安全下载源…", updateReadyToInstall = false)
            }
            val (ok, msg) = NativeBridge.downloadAndVerifyUpdateApk(
                context = appContext,
                urls = info.downloadUrls,
                expectedSha256 = info.sha256,
                cancelled = cancelFlag,
            ) { pct, text ->
                _uiState.update { it.copy(updateProgress = pct, updateStatusText = text) }
            }
            _uiState.update {
                it.copy(
                    updateDownloading = false,
                    updateProgress = if (ok) 100 else 0,
                    updateStatusText = msg,
                    updateReadyToInstall = ok,
                )
            }
            if (!ok) showToast(msg)
        }
    }

    fun cancelUpdateDownload() {
        activeUpdateCancel?.set(true)
        activeUpdateCancel = null
        _uiState.update { it.copy(updateDownloading = false, updateStatusText = "已取消下载") }
    }

    // ---- Clear Local Data ----

    fun clearAllLocalData() {
        viewModelScope.launch {
            repository.clearAll()
            val fresh = PersistedStoreState()
            applyStoreState(fresh, authenticated = false, resetWeek = true)
            refreshNativeSnapshots()
            showToast("已清空全部本地数据")
        }
    }

    // ---- Internal Helpers ----

    private fun mutateVisualPref(transform: (PersistedStoreState) -> PersistedStoreState) {
        val next = transform(_uiState.value.store)
        val bg = next.backgroundSettings
        val hasBg = (bg.type == "image" || bg.type == "video") &&
            bg.uri.isNotBlank() && java.io.File(bg.uri).isFile
        _uiState.update { it.copy(store = next, hasCustomBackground = hasBg) }
        viewModelScope.launch { repository.save(next) }
    }

    private fun mutateStore(transform: (PersistedStoreState) -> PersistedStoreState) {
        val next = transform(_uiState.value.store)
        applyStoreState(next, authenticated = _uiState.value.authenticated, resetWeek = false)
        viewModelScope.launch {
            repository.save(next)
            repository.pushDerivedToNative(next, next.calendarSyncPrefs.dedupNativeWhenCalendar)
            autoSyncCalendarIfEnabled(next)
        }
    }

    private suspend fun autoSyncCalendarIfEnabled(store: PersistedStoreState) {
        val cal = _uiState.value.calendarStatus
        if (!cal.autoSyncEnabled || !cal.hasPermission) return
        val visible = ScheduleDomain.buildVisibleCourseOccurrences(
            store.schoolCourses,
            store.customCourseRules,
            store.hiddenSchoolEntries.map { it.key }.toSet(),
            store.anchor,
        )
        val exams = ExamDomain.mergeExamLists(store.officialExams, store.customExams)
        val firstMonday = store.anchor?.let { it.monday.minusWeeks((it.week - 1).toLong()) }
            ?: ScheduleDomain.fallbackSemesterStartMonday(store.semester)
        val events = ScheduleDomain.buildCalendarSyncEvents(
            courses = visible,
            exams = exams,
            tasks = store.tasks,
            firstWeekMonday = firstMonday,
            includeCourses = store.calendarSyncPrefs.includeCourses,
            includeExams = store.calendarSyncPrefs.includeExams,
            includeTasks = store.calendarSyncPrefs.includeTasks,
            courseLeadMinutes = store.reminderSettings.leadMinutes,
            examLeadMinutes = store.reminderSettings.examLeadMinutes,
        )
        val updated = NativeBridge.syncCalendarEvents(appContext, events, store.calendarSyncPrefs.selectedCalendarId, true)
        _uiState.update { it.copy(calendarStatus = updated) }
    }

    private fun applyStoreState(
        store: PersistedStoreState,
        authenticated: Boolean,
        loadedFlag: Boolean = _uiState.value.loaded,
        resetWeek: Boolean,
    ) {
        val hiddenKeys = store.hiddenSchoolEntries.map { it.key }.toSet()
        val visibleCourses = ScheduleDomain.buildVisibleCourseOccurrences(
            store.schoolCourses,
            store.customCourseRules,
            hiddenKeys,
            store.anchor,
        )
        val mergedExams = ExamDomain.mergeExamLists(store.officialExams, store.customExams)
        val sortedTasks = TaskDomain.sortTasks(store.tasks)
        val weeks = visibleCourses.map { it.week }.filter { it > 0 }.distinct().sorted()
            .ifEmpty { (1..20).toList() }
        val detectedWeek = ScheduleDomain.detectCurrentWeek(visibleCourses, LocalDate.now(), store.anchor)
            ?: weeks.first()

        val bg = store.backgroundSettings
        val hasBg = (bg.type == "image" || bg.type == "video") &&
            bg.uri.isNotBlank() && java.io.File(bg.uri).isFile

        _uiState.update { cur ->
            val nextWeek = if (resetWeek || cur.selectedWeek !in weeks) detectedWeek else cur.selectedWeek
            val filteredGrades = GradeDomain.filterGradesByNature(store.grades, cur.gradeFilter)
            cur.copy(
                loaded = loadedFlag,
                store = store,
                hasCustomBackground = hasBg,
                visibleCourses = visibleCourses,
                mergedExams = mergedExams,
                sortedTasks = sortedTasks,
                availableWeeks = weeks,
                currentWeek = detectedWeek,
                selectedWeek = nextWeek,
                gradeSummary = GradeDomain.summarizeGradeData(filteredGrades),
                authenticated = authenticated,
            )
        }
    }
}
