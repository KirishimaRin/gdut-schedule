import {
  academicWeekForDate,
  buildCalendarSyncEvents,
  buildCourseEvents,
  buildDailyCourseReminderEvents,
  buildVisibleCourseOccurrences,
  clockForPeriod,
  coursesForWeek,
  describeCourseConflict,
  detectCurrentWeek,
  escapeHtml,
  expandCustomCourseRule,
  findCustomCourseConflicts,
  formatCourseTime,
  getWeekAnchor,
  localDateKey,
  materializeSchoolCourses,
  mergeSemesterWithWeek,
  normalizeCourses,
  parseApiResponse,
  parseDateKey,
  PERIOD_TIMES,
  serializeCourses,
  swipeWeekDelta,
  toIcs,
} from "./schedule.js";
import {
  buildExamReminderEvents,
  EXAM_REMINDER_AFTER_START_MINUTES,
  examCountdown,
  examPeriodRange,
  mergeExamLists,
  normalizeCustomExams,
  normalizeExams,
  parseExamResponse,
  sortExams,
} from "./exams.js";
import {
  formatGradeCredit,
  formatGradeGpa,
  gradesTowardGpa,
  normalizeGrades,
  parseGradeResponse,
  summarizeGradeData,
} from "./grades.js";
import {
  TASKS_STORAGE_KEY,
  buildTaskReminderEvents,
  buildUpcomingScheduleSummary,
  sortTasks,
  taskCountdown,
} from "./tasks.js";
import {
  ensureTasksLoaded,
  handleTaskListClick,
  handleTaskSubmit,
  loadTasksFromStorage,
  openTaskDialog,
  renderTasks,
  switchScheduleSubTab,
  syncNativeCompletedTasks,
  updateScheduleSubTabBadges,
} from "./tasks-view.js";

import {
  AUTO_REFRESH_MS,
  BACKGROUND_STORAGE_KEY,
  BASE_URL,
  DEFAULT_REMINDER_SETTINGS,
  EXAM_AUTO_REFRESH_MS,
  EXAM_STORAGE_KEY,
  EXAM_STORAGE_VERSION,
  GRADE_AUTO_REFRESH_MS,
  GRADE_STORAGE_KEY,
  REMINDER_STORAGE_KEY,
  SEMESTER,
  SEMESTER_START_MONDAY,
  STORAGE_KEY,
  STORAGE_VERSION,
  VIEW_NAV_ORDER,
  WEEKEND_STORAGE_KEY,
  $,
  appActions,
  applyThemeMode,
  clearError,
  closeDialog,
  elements,
  finishLoading,
  formatDate,
  initializeTheme,
  mondayForDate,
  mondayForWeek,
  openDialog,
  requestConfirmation,
  safeStorageSet,
  settleConfirmation,
  showError,
  showLoading,
  state,
  toast,
  updateSyncButton,
} from "./app-core.js";
import {
  bindPickerEvents,
  closePicker,
  openPicker,
  setPickerInputValue,
  setSegmentedValue,
  syncAllPickerTriggers,
} from "./picker.js";
import {
  applyBackgroundTransform,
  bindPersonalizeEvents,
  handleBrowserBackgroundFile,
  handleDailyReminderTimeChange,
  handleReminderRangeChange,
  handleReminderRangeInput,
  leaveBackgroundAdjustment,
  loadCustomizationSettings,
  openBackgroundAdjustment,
  openBackgroundPicker,
  renderBackgroundPreview,
  renderPersonalize,
  resetBackgroundSettings,
  resetReminders,
  syncBackgroundPreviewRatio,
} from "./personalize.js";
import {
  confirmDeleteCustomWeeks,
  confirmRestorePendingSchoolCourses,
  coursePeriodLabel,
  deleteActiveCourseOccurrence,
  deleteCustomRule,
  ensurePeriodSelects,
  handleCustomCourseSubmit,
  openCustomCourseDialog,
  openDeleteWeeksDialog,
  openRestoreSchoolDialog,
  reconcileHiddenSchoolCourses,
  renderCustomSchedule,
  restoreAllHiddenCourses,
  restoreHiddenCourse,
  updateCustomCoursePeriodHint,
} from "./custom-schedule.js";
import {
  deleteCustomExam,
  handleExamListAction,
  handleExamSubmit,
  openExamDetailsFromSchedule,
  openExamDialog,
  renderExams,
} from "./exams-view.js";
import { renderGrades } from "./grades-view.js";

function setView(view) {
  const previousView = state.view;
  state.view = ["schedule", "custom", "exams", "grades", "mine", "personalize"].includes(view)
    ? view
    : "schedule";
  const panels = [
    elements.scheduleView,
    elements.customView,
    elements.examsView,
    elements.gradesView,
    elements.mineView,
    elements.personalizeView,
  ];
  for (const panel of panels) {
    panel.classList.remove("md-nav-forward", "md-nav-backward");
    panel.classList.add("md-nav-settled");
  }
  let activePanel = null;
  let navigationDirection = "";
  if (previousView !== state.view) {
    navigationDirection =
      (VIEW_NAV_ORDER[state.view] ?? 0) >= (VIEW_NAV_ORDER[previousView] ?? 0)
        ? "md-nav-forward"
        : "md-nav-backward";
    activePanel = {
      schedule: elements.scheduleView,
      custom: elements.customView,
      exams: elements.examsView,
      grades: elements.gradesView,
      mine: elements.mineView,
      personalize: elements.personalizeView,
    }[state.view];
  }
  const isSchedule = state.view === "schedule";
  const isCustom = state.view === "custom";
  const isExams = state.view === "exams";
  const isGrades = state.view === "grades";
  const isMine = state.view === "mine";
  const isPersonalize = state.view === "personalize";
  elements.scheduleView.classList.toggle("hidden", !isSchedule);
  elements.customView.classList.toggle("hidden", !isCustom);
  elements.examsView.classList.toggle("hidden", !isExams);
  elements.gradesView.classList.toggle("hidden", !isGrades);
  elements.mineView.classList.toggle("hidden", !isMine);
  elements.personalizeView.classList.toggle("hidden", !isPersonalize);
  elements.syncBtn.classList.toggle(
    "hidden",
    isCustom || isExams || isGrades || isPersonalize,
  );
  elements.backBtn.classList.toggle("hidden", !isCustom);
  elements.pageTitle.textContent =
    state.view === "schedule"
      ? "课表"
      : state.view === "custom"
        ? "自定义课表"
      : state.view === "exams"
        ? "日程"
        : state.view === "grades"
          ? "成绩"
          : state.view === "personalize"
            ? "自定义"
          : "我的";
  elements.syncBtn.setAttribute(
    "aria-label",
    isExams ? "刷新考试安排" : "刷新课表",
  );
  elements.syncBtn.title = isExams ? "刷新考试安排" : "刷新课表";
  const dockButtons = [...document.querySelectorAll(".dock-item")];
  let activeDockIndex = 0;
  for (const [index, button] of dockButtons.entries()) {
    const active =
      button.dataset.view === state.view ||
      (isCustom && button.dataset.view === "schedule");
    if (active) activeDockIndex = index;
    button.classList.toggle("active", active);
    button.setAttribute("aria-current", active ? "page" : "false");
  }
  const dockNav = document.querySelector(".dock");
  dockNav?.style.setProperty("--dock-index", String(activeDockIndex));
  if (isCustom) {
    ensurePeriodSelects();
    renderCustomSchedule();
  }
  if (isMine) {
    loadExamState();
    ensureTasksLoaded();
    loadGradeState();
    renderAccount();
    renderCalendarSyncCard();
    requestAnimationFrame(() => {
      refreshFocusStatus();
      refreshCalendarSyncStatus();
    });
  }
  if (isExams) {
    loadExamState();
    renderExams();
    renderTasks();
  }
  if (isGrades) {
    loadGradeState();
    renderGrades();
  }
  if (isPersonalize) {
    renderPersonalize();
  }
  if (previousView !== state.view) {
    window.scrollTo({ top: 0, behavior: "auto" });
    if (activePanel && navigationDirection) {
      if (typeof window.startPageRise === "function") {
        window.startPageRise(activePanel, navigationDirection);
      } else {
        activePanel.classList.add(navigationDirection);
      }
    }
  }
}


function fallbackCourseAnchor() {
  const monday = mondayForDate(new Date());
  const week = academicWeekForDate(monday, {
    week: 1,
    monday: SEMESTER_START_MONDAY,
  });
  if (!Number.isFinite(week) || week < 1) {
    return {
      week: 1,
      monday: new Date(
        SEMESTER_START_MONDAY.getFullYear(),
        SEMESTER_START_MONDAY.getMonth(),
        SEMESTER_START_MONDAY.getDate(),
      ),
    };
  }
  return { week, monday };
}

function ensureCourseAnchor() {
  if (!state.anchor && (state.customCourseRules.length || state.schoolCourses.length)) {
    state.anchor = fallbackCourseAnchor();
  }
}

function normalizeCustomRule(rule) {
  if (!rule || typeof rule !== "object") return null;
  const startDate = parseDateKey(rule.startDate);
  const repeat = Boolean(rule.repeat);
  const endDate = parseDateKey(rule.endDate || rule.startDate);
  const startPeriod = Math.max(1, Math.min(12, Number(rule.startPeriod) || 1));
  const endPeriod = Math.max(
    startPeriod,
    Math.min(12, Number(rule.endPeriod) || startPeriod),
  );
  if (
    !startDate ||
    !endDate ||
    endDate < startDate ||
    !String(rule.name || "").trim()
  ) {
    return null;
  }
  return {
    id: String(rule.id || `custom-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`),
    name: String(rule.name).trim(),
    room: String(rule.room || "").trim(),
    startDate: localDateKey(startDate),
    endDate: localDateKey(endDate),
    repeat,
    startPeriod,
    endPeriod,
    excludedDates: [
      ...new Set(
        (Array.isArray(rule.excludedDates) ? rule.excludedDates : [])
          .filter((value) => parseDateKey(value))
          .map(String),
      ),
    ],
    createdAt: Number(rule.createdAt) || Date.now(),
  };
}

function normalizeHiddenCourse(entry) {
  const key =
    typeof entry === "string"
      ? entry
      : entry?.key || entry?.schoolOccurrenceKey || "";
  if (!key) return null;
  return {
    key: String(key),
    name: String(entry?.name || entry?.courseName || "学校课程"),
    dateKey: String(entry?.dateKey || ""),
    timeLabel: String(entry?.timeLabel || ""),
    room: String(entry?.room || ""),
    hiddenAt: Number(entry?.hiddenAt) || Date.now(),
  };
}

function refreshCourseOccurrences() {
  ensureCourseAnchor();
  state.courses = buildVisibleCourseOccurrences(
    state.schoolCourses,
    state.customCourseRules,
    state.hiddenSchoolCourses,
    state.anchor,
  );
}


function persistedState() {
  return {
    schemaVersion: STORAGE_VERSION,
    semester: state.semester || SEMESTER,
    // Keep one course representation so reload does not parse duplicate rows.
    rawSchoolCourses: serializeCourses(state.schoolCourses),
    customCourseRules: state.customCourseRules,
    hiddenSchoolCourses: state.hiddenSchoolCourses,
    anchor:
      state.anchor?.monday && !Number.isNaN(state.anchor.monday.getTime())
        ? { week: state.anchor.week, monday: localDateKey(state.anchor.monday) }
        : null,
    selectedWeek: state.selectedWeek,
    fetchedAt: state.fetchedAt,
    authenticated: state.authenticated,
  };
}

function saveState() {
  refreshCourseOccurrences();
  safeStorageSet(STORAGE_KEY, JSON.stringify(persistedState()));
  syncFocusSchedule();
}

function persistSelection() {
  safeStorageSet(STORAGE_KEY, JSON.stringify(persistedState()));
}

function loadState() {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY));
    if (!saved) return false;
    const schoolRecords =
      saved.rawSchoolCourses ||
      saved.schoolCourses ||
      saved.rawCourses ||
      saved.courses ||
      [];
    state.schoolCourses = Array.isArray(schoolRecords)
      ? normalizeCourses(schoolRecords)
      : [];
    state.customCourseRules = (
      Array.isArray(saved.customCourseRules) ? saved.customCourseRules : []
    )
      .map(normalizeCustomRule)
      .filter(Boolean);
    state.hiddenSchoolCourses = (
      Array.isArray(saved.hiddenSchoolCourses) ? saved.hiddenSchoolCourses : []
    )
      .map(normalizeHiddenCourse)
      .filter(Boolean);
    // A stale manually selected week must not override the school's current week.
    state.semester =
      typeof saved.semester === "string" && /^\d{6}$/.test(saved.semester)
        ? saved.semester
        : null;
    state.selectedWeek = null;
    state.fetchedAt = saved.fetchedAt;
    const savedMonday = saved.anchor?.monday
      ? parseDateKey(saved.anchor.monday) || new Date(saved.anchor.monday)
      : null;
    state.anchor =
      saved.anchor &&
      Number(saved.anchor.week) > 0 &&
      savedMonday &&
      !Number.isNaN(savedMonday.getTime())
        ? { week: Number(saved.anchor.week), monday: savedMonday }
        : null;
    state.authenticated = Boolean(saved.authenticated);
    refreshCourseOccurrences();
    state.hasSynced = state.schoolCourses.length > 0 || state.customCourseRules.length > 0;
    // Campus session cookies are short-lived; keep cached login snapshot without auto-refreshing on launch.
    state.autoRefreshPending = false;
    return state.hasSynced;
  } catch {
    return false;
  }
}

function persistedExamState() {
  return {
    schemaVersion: EXAM_STORAGE_VERSION,
    officialExams: state.officialExams,
    customExams: state.customExams,
    fetchedAt: state.examFetchedAt,
    authenticated: state.examAuthenticated,
  };
}

function saveExamState() {
  state.exams = mergeExamLists(state.officialExams, state.customExams, new Date());
  safeStorageSet(EXAM_STORAGE_KEY, JSON.stringify(persistedExamState()));
}

function loadExamState() {
  if (state.examStateLoaded) return state.examHasSynced;
  state.examStateLoaded = true;
  try {
    const saved = JSON.parse(localStorage.getItem(EXAM_STORAGE_KEY));
    if (!saved) return false;
    const hadRows = Array.isArray(saved.officialExams) || Array.isArray(saved.exams);
    state.officialExams = normalizeExams(
      Array.isArray(saved.officialExams)
        ? saved.officialExams
        : Array.isArray(saved.exams)
          ? saved.exams
          : [],
      new Date(),
    );
    state.customExams = normalizeCustomExams(
      Array.isArray(saved.customExams) ? saved.customExams : [],
      new Date(),
    );
    state.exams = mergeExamLists(state.officialExams, state.customExams, new Date());
    state.examFetchedAt = Number(saved.fetchedAt) || null;
    state.examAuthenticated = Boolean(saved.authenticated);
    state.examHasSynced = hadRows;
    return hadRows || state.customExams.length > 0;
  } catch {
    return false;
  }
}

function persistedGradeState() {
  return {
    schemaVersion: 1,
    grades: state.grades,
    fetchedAt: state.gradeFetchedAt,
    authenticated: state.gradeAuthenticated,
  };
}

function saveGradeState() {
  safeStorageSet(GRADE_STORAGE_KEY, JSON.stringify(persistedGradeState()));
}

function loadGradeState() {
  if (state.gradeStateLoaded) return state.gradeHasSynced;
  state.gradeStateLoaded = true;
  try {
    const saved = JSON.parse(localStorage.getItem(GRADE_STORAGE_KEY));
    if (!saved) return false;
    const hadRows = Array.isArray(saved.grades);
    state.grades = normalizeGrades(hadRows ? saved.grades : []);
    state.gradeFetchedAt = Number(saved.fetchedAt) || null;
    state.gradeAuthenticated = Boolean(saved.authenticated);
    state.gradeHasSynced = hadRows;
    return hadRows;
  } catch {
    return false;
  }
}

function isCalendarPrimaryDedupActive() {
  if (state.calendarSync?.status?.hasPermission === false) {
    return false;
  }
  const syncedTotal =
    state.calendarSync?.status != null
      ? Number(state.calendarSync.status.syncedTotal || 0)
      : Number(state.calendarSync?.lastKnownSyncedTotal || 0);
  return (
    state.permissionGuide?.deliveryMode === "calendar" &&
    state.permissionGuide?.dedupNativeWhenCalendar !== false &&
    syncedTotal > 0
  );
}

function focusEvents() {
  const now = new Date();
  const skipSyncedCourses =
    isCalendarPrimaryDedupActive() && state.calendarSync?.includeCourses !== false;
  const skipSyncedExams =
    isCalendarPrimaryDedupActive() && state.calendarSync?.includeExams !== false;
  const skipSyncedTasks =
    isCalendarPrimaryDedupActive() && state.calendarSync?.includeTasks !== false;
  const courseEvents = skipSyncedCourses
    ? []
    : buildCourseEvents(state.courses, state.anchor, now, {
        leadMinutes: state.reminderSettings.leadMinutes,
        afterStartMinutes: state.reminderSettings.afterStartMinutes,
      }).slice(0, 620);
  const examEvents = skipSyncedExams
    ? []
    : buildExamReminderEvents(state.exams, now, {
        leadMinutes: state.reminderSettings.examLeadMinutes,
      });
  const taskEvents = skipSyncedTasks
    ? []
    : buildTaskReminderEvents(state.tasks, now, {
        nodeTime: "09:00",
        nodeMinutes: 30,
      });
  const dailyCourseEvents = buildDailyCourseReminderEvents(
    state.courses,
    state.anchor,
    now,
    90,
    {
      reminderTime: state.reminderSettings.dailyReminderTime,
      displayMinutes: state.reminderSettings.dailyDisplayMinutes,
      upcomingSummaryForDate: (targetDate) =>
        buildUpcomingScheduleSummary(state.exams, state.tasks, targetDate, 7),
    },
  );
  return [...courseEvents, ...examEvents, ...taskEvents, ...dailyCourseEvents]
    .sort(
      (left, right) =>
        Number(left.notifyAt || left.startAt) -
        Number(right.notifyAt || right.startAt),
    )
    .slice(0, 900);
}

function buildWidgetSnapshot() {
  const now = new Date();
  const todayKey = localDateKey(now);
  const tomorrow = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
  const tomorrowKey = localDateKey(tomorrow);
  const courses = Array.isArray(state.courses) ? state.courses : [];
  const currentWeek =
    detectCurrentWeek(courses, now, state.anchor) || state.selectedWeek;
  const formatWidgetCourses = (list) =>
    list.slice(0, 12).map((c) => {
      const startPeriod = Number(c.startPeriod) || 1;
      const endPeriod = Number(c.endPeriod) || startPeriod;
      return {
        name: c.name,
        room: c.room || "",
        teacher: c.teacher || "",
        startPeriod,
        endPeriod,
        startTime: clockForPeriod(startPeriod, "start") || "",
        endTime: clockForPeriod(endPeriod, "end") || "",
        period:
          startPeriod === endPeriod
            ? `${startPeriod}节`
            : `${startPeriod}-${endPeriod}节`,
      };
    });

  const todayList = formatWidgetCourses(
    courses
      .filter((c) => c.dateKey === todayKey)
      .sort((a, b) => Number(a.startPeriod) - Number(b.startPeriod)),
  );
  const tomorrowList = formatWidgetCourses(
    courses
      .filter((c) => c.dateKey === tomorrowKey)
      .sort((a, b) => Number(a.startPeriod) - Number(b.startPeriod)),
  );

  const allPendingTasks = sortTasks(state.tasks || [], now).filter((t) => !t.done);
  const pendingTasks = allPendingTasks
    .slice(0, 20)
    .map((t) => {
      const cd = taskCountdown(t, now);
      return {
        id: t.id,
        title: t.title,
        course: t.course || "",
        due: `${t.dueDate.slice(5)} ${t.dueTime}`,
        dueDate: t.dueDate,
        dueAt: t.dueAt,
        badge: cd.label,
        level: cd.level,
      };
    });

  const weekdays = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];
  const headerWeek = currentWeek ? `第 ${currentWeek} 周` : "当前学期";
  const tomorrowWeek =
    detectCurrentWeek(courses, tomorrow, state.anchor) || currentWeek;
  const tomorrowHeaderWeek = tomorrowWeek ? `第 ${tomorrowWeek} 周` : "当前学期";
  const mondayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const dow = mondayStart.getDay() || 7;
  mondayStart.setDate(mondayStart.getDate() - dow + 1);
  const weekStartKey = localDateKey(mondayStart);
  const coursesByDate = {};
  for (const c of courses) {
    if (!c?.dateKey || c.dateKey < weekStartKey) continue;
    if (!coursesByDate[c.dateKey]) coursesByDate[c.dateKey] = [];
    coursesByDate[c.dateKey].push(c);
  }
  const compactCoursesByDate = {};
  for (const [dateKey, list] of Object.entries(coursesByDate)) {
    compactCoursesByDate[dateKey] = formatWidgetCourses(
      list.sort((a, b) => Number(a.startPeriod) - Number(b.startPeriod)),
    );
  }
  const widgetAnchor = state.anchor || (courses.length ? fallbackCourseAnchor() : null);
  const anchorDateKey = widgetAnchor?.monday ? localDateKey(widgetAnchor.monday) : "";
  const anchorWeek = widgetAnchor?.week ? Number(widgetAnchor.week) : 0;

  return {
    updatedAt: Date.now(),
    dateKey: todayKey,
    tomorrowDateKey: tomorrowKey,
    weekLabel: `${headerWeek} · ${weekdays[now.getDay()]}`,
    tomorrowWeekLabel: `${tomorrowHeaderWeek} · ${weekdays[tomorrow.getDay()]}`,
    anchorDateKey,
    anchorWeek,
    courseHeader: "今日课程",
    courses: todayList,
    todayCourses: todayList,
    tomorrowCourses: tomorrowList,
    coursesByDate: compactCoursesByDate,
    pendingCount: allPendingTasks.length,
    tasksTruncated: allPendingTasks.length > pendingTasks.length,
    tasks: pendingTasks,
  };
}

let lastWidgetPayloadJson = "";

function syncWidgetSnapshot() {
  const api = window.GDUTSchedule;
  if (!api?.syncWidgetData) return;
  try {
    const payload = JSON.stringify(buildWidgetSnapshot());
    if (payload === lastWidgetPayloadJson) return;
    lastWidgetPayloadJson = payload;
    api.syncWidgetData(payload);
  } catch {
    // Non-Android browser preview
  }
}

let focusSyncTimer = null;
let lastFocusPayloadJson = "";
const FOCUS_SYNC_DELAY_MS = 300;

function compactFocusPayload(events, maxLength = 460_000) {
  const slim = (events || []).map((event) => {
    const { courses: _courses, courseNames: _courseNames, ...rest } = event;
    return rest;
  });
  let payload = JSON.stringify(slim);
  if (payload.length <= maxLength) return payload;
  let low = 0;
  let high = slim.length;
  while (low < high) {
    const mid = Math.ceil((low + high) / 2);
    if (JSON.stringify(slim.slice(0, mid)).length <= maxLength) {
      low = mid;
    } else {
      high = mid - 1;
    }
  }
  return JSON.stringify(slim.slice(0, low));
}

function flushFocusSchedule() {
  focusSyncTimer = null;
  const api = window.GDUTSchedule;
  syncWidgetSnapshot();
  if (!api?.syncFocusEvents) return;
  try {
    const payload = compactFocusPayload(focusEvents());
    if (payload === lastFocusPayloadJson) return;
    lastFocusPayloadJson = payload;
    api.syncFocusEvents(payload);
  } catch {
    // Browser preview and non-Android shells do not have the native bridge.
  }
}

function syncFocusSchedule({ skipCalendarAutoSync = false } = {}) {
  if (!window.GDUTSchedule?.syncFocusEvents) return;
  if (focusSyncTimer !== null) clearTimeout(focusSyncTimer);
  focusSyncTimer = setTimeout(flushFocusSchedule, FOCUS_SYNC_DELAY_MS);
  if (!skipCalendarAutoSync) {
    scheduleAutoCalendarSync();
  }
}

const PERMISSION_GUIDE_STORAGE_KEY = "gdut-permission-guide-v1";
const DELIVERY_WIZARD_VERSION = 1;

function loadPermissionGuideState() {
  try {
    const raw = JSON.parse(
      localStorage.getItem(PERMISSION_GUIDE_STORAGE_KEY) || "null",
    );
    state.permissionGuide = {
      autostartConfirmed: Boolean(raw?.autostartConfirmed),
      islandConfirmed: Boolean(raw?.islandConfirmed),
      firstSyncPrompted: Boolean(raw?.firstSyncPrompted),
      deliveryMode:
        raw?.deliveryMode === "calendar" || raw?.deliveryMode === "native"
          ? raw.deliveryMode
          : "",
      dedupNativeWhenCalendar: raw?.dedupNativeWhenCalendar !== false,
      deliveryWizardVersion: Number(raw?.deliveryWizardVersion) || 0,
    };
  } catch {
    state.permissionGuide = {
      autostartConfirmed: false,
      islandConfirmed: false,
      firstSyncPrompted: false,
      deliveryMode: "",
      dedupNativeWhenCalendar: true,
      deliveryWizardVersion: 0,
    };
  }
}

function savePermissionGuideState() {
  try {
    localStorage.setItem(
      PERMISSION_GUIDE_STORAGE_KEY,
      JSON.stringify(state.permissionGuide),
    );
  } catch {
    // Ignore storage quota errors
  }
}

function resolveBrandGuide(status) {
  const vendorMode = status?.vendorMode || "standard";
  const sdkInt = Number(status?.sdkInt || 0);
  const rawIdentity = `${status?.manufacturer || ""} ${status?.brand || ""}`.toLowerCase();
  const brandFamily =
    status?.brandFamily ||
    (vendorMode === "xiaomi"
      ? "xiaomi"
      : vendorMode === "coloros"
        ? "coloros"
        : vendorMode === "originos"
          ? "originos"
          : rawIdentity.includes("honor")
            ? "honor"
            : rawIdentity.includes("huawei") || rawIdentity.includes("harmony")
              ? "huawei"
              : rawIdentity.includes("samsung")
                ? "samsung"
                : "standard");

  if (brandFamily === "coloros") {
    if (brandFamily === "samsung") {
    const hasNativeLive = sdkInt >= 36;
    return {
      family: "samsung",
      label: "三星（One UI）",
      autostartPath:
        "路径：设置 → 应用程序 → 广工课表 → 电池 → 选择「不受限制」，防止休眠拦截提醒。",
      islandGroupTitle: hasNativeLive
        ? "二、实时通知与 Now Bar（Samsung One UI）"
        : "二、横幅提醒与锁屏日程（Samsung One UI）",
      islandTitle: hasNativeLive ? "开启实时通知权限" : "开启锁屏与横幅通知",
      islandTag: hasNativeLive ? "系统策略" : "横幅必看",
      islandDesc:
        "三星锁屏 Now Bar 原生接入三星日历日程；同步到系统日历即可在锁屏实时窗展示下节课，并联动 Galaxy Watch。",
      islandPath:
        "路径：优先推荐上方「同步到系统日历」；若仅用 App 提醒，请开启通知与不受限电池。",
      expectIsland: "Now Bar / 系统日历",
      supportsIsland: hasNativeLive,
      canDetectIsland: hasNativeLive,
      usePromotedIntent: hasNativeLive,
    };
  }

  const hasNativeLive = sdkInt >= 36;
    return {
      family: "coloros",
      label: hasNativeLive ? "ColorOS 16（OPPO / 一加 / 真我）" : "ColorOS（OPPO / 一加 / 真我）",
      autostartPath:
        "路径：应用管理 → 广工课表 → 耗电管理 → 开启「允许完全后台行为」和「允许应用自启动」。",
      islandGroupTitle: hasNativeLive
        ? "二、开启流体云 / 实时通知（OPPO / 一加 / 真我）"
        : "二、本机提醒样式说明（OPPO / 一加 / 真我）",
      islandTitle: hasNativeLive ? "开启流体云 / 实时通知权限" : "高优先级横幅提醒",
      islandTag: hasNativeLive ? "上岛必开" : "无需开岛",
      islandDesc: hasNativeLive
        ? "Android 16 需单独开启实时通知授权，否则只会显示普通横幅，不会在顶部显示流体云胶囊。"
        : "当前系统版本低于 Android 16，提醒将以高优先级顶部横幅和锁屏通知展示，无需额外开启流体云。",
      islandPath: hasNativeLive
        ? "路径：点「去开启」优先直达实时通知页；若未看到，请到「系统设置 → 通知与控制中心 → 流体云」开启广工课表。"
        : "路径：确保通知管理中已允许「横幅通知」与「锁屏通知」。",
      expectIsland: "流体云胶囊",
      supportsIsland: hasNativeLive,
      canDetectIsland: hasNativeLive,
      usePromotedIntent: hasNativeLive,
    };
  }

  if (brandFamily === "xiaomi") {
    const islandCapable = Boolean(status?.islandFeature === true && Number(status?.protocol || 0) >= 3);
    return {
      family: "xiaomi",
      label: "小米 / Redmi（HyperOS）",
      autostartPath:
        "路径：点「去开启」直达「自启动管理」勾选广工课表；同时在省电策略中选择「无限制」，避免划掉后台或重启后漏推。",
      islandGroupTitle: islandCapable
        ? "二、开启小米超级岛（焦点通知）"
        : "二、本机提醒样式说明（小米 / Redmi）",
      islandTitle: islandCapable ? "开启焦点通知权限" : "高优先级横幅提醒",
      islandTag: islandCapable ? "上岛必开" : "无需开岛",
      islandDesc: islandCapable
        ? "开启后，课前倒计时、考试安排和明日课程会以超级岛胶囊形式常驻状态栏顶部。"
        : "当前系统未提供 HyperOS 3 超级岛能力，提醒会以高优先级通知栏与锁屏横幅展示。",
      islandPath: islandCapable
        ? "路径：点「去开启」→ 打开「焦点通知」开关；若侧载安装包未显示该开关，受系统白名单限制会自动退回高优先级横幅提醒。"
        : "路径：在系统通知设置中保持「允许通知」与「悬浮通知」开启即可。",
      expectIsland: "小米超级岛",
      supportsIsland: islandCapable,
      canDetectIsland: islandCapable,
      usePromotedIntent: false,
    };
  }

  if (brandFamily === "originos") {
    if (brandFamily === "samsung") {
    const hasNativeLive = sdkInt >= 36;
    return {
      family: "samsung",
      label: "三星（One UI）",
      autostartPath:
        "路径：设置 → 应用程序 → 广工课表 → 电池 → 选择「不受限制」，防止休眠拦截提醒。",
      islandGroupTitle: hasNativeLive
        ? "二、实时通知与 Now Bar（Samsung One UI）"
        : "二、横幅提醒与锁屏日程（Samsung One UI）",
      islandTitle: hasNativeLive ? "开启实时通知权限" : "开启锁屏与横幅通知",
      islandTag: hasNativeLive ? "系统策略" : "横幅必看",
      islandDesc:
        "三星锁屏 Now Bar 原生接入三星日历日程；同步到系统日历即可在锁屏实时窗展示下节课，并联动 Galaxy Watch。",
      islandPath:
        "路径：优先推荐上方「同步到系统日历」；若仅用 App 提醒，请开启通知与不受限电池。",
      expectIsland: "Now Bar / 系统日历",
      supportsIsland: hasNativeLive,
      canDetectIsland: hasNativeLive,
      usePromotedIntent: hasNativeLive,
    };
  }

  const hasNativeLive = sdkInt >= 36;
    return {
      family: "originos",
      label: hasNativeLive ? "OriginOS 6（vivo / iQOO）" : "vivo / iQOO（OriginOS）",
      autostartPath:
        "路径：i管家 → 应用管理 → 权限管理 → 自启动，开启「广工课表」防止划掉后台卡片或重启后失效。",
      islandGroupTitle: hasNativeLive
        ? "二、开启原子岛 / 实时通知（vivo / iQOO）"
        : "二、OriginOS 原子岛与后台高耗电",
      islandTitle: hasNativeLive
        ? "开启实时通知（原子岛）权限"
        : "确认原子通知与后台高耗电",
      islandTag: hasNativeLive ? "上岛必开" : "系统策略",
      islandDesc: hasNativeLive
        ? "OriginOS 6（Android 16）需开启实时通知权限才能投射到顶部原子岛；未开启时自动以高优先级横幅提醒。"
        : "当前系统低于 Android 16，OriginOS 私有原子通知受系统白名单限制；已按官方字段尝试，未上岛时自动显示高优先级顶部横幅。",
      islandPath: hasNativeLive
        ? "路径：点「去开启」优先直达实时通知授权页并允许「广工课表」；若未看到，请前往「系统设置 → 通知与状态栏 → 原子岛」开启。"
        : "路径：系统设置 → 通知与状态栏 → 原子通知，确认未屏蔽广工课表；并在电池中开启「允许后台高耗电」。",
      expectIsland: hasNativeLive ? "原子岛胶囊" : "原子岛 / 横幅",
      supportsIsland: true,
      canDetectIsland: hasNativeLive,
      usePromotedIntent: hasNativeLive,
    };
  }

  if (brandFamily === "honor" || brandFamily === "huawei") {
    if (brandFamily === "samsung") {
    const hasNativeLive = sdkInt >= 36;
    return {
      family: "samsung",
      label: "三星（One UI）",
      autostartPath:
        "路径：设置 → 应用程序 → 广工课表 → 电池 → 选择「不受限制」，防止休眠拦截提醒。",
      islandGroupTitle: hasNativeLive
        ? "二、实时通知与 Now Bar（Samsung One UI）"
        : "二、横幅提醒与锁屏日程（Samsung One UI）",
      islandTitle: hasNativeLive ? "开启实时通知权限" : "开启锁屏与横幅通知",
      islandTag: hasNativeLive ? "系统策略" : "横幅必看",
      islandDesc:
        "三星锁屏 Now Bar 原生接入三星日历日程；同步到系统日历即可在锁屏实时窗展示下节课，并联动 Galaxy Watch。",
      islandPath:
        "路径：优先推荐上方「同步到系统日历」；若仅用 App 提醒，请开启通知与不受限电池。",
      expectIsland: "Now Bar / 系统日历",
      supportsIsland: hasNativeLive,
      canDetectIsland: hasNativeLive,
      usePromotedIntent: hasNativeLive,
    };
  }

  const hasNativeLive = sdkInt >= 36;
    const brandName = brandFamily === "honor" ? "荣耀（MagicOS）" : "华为（HarmonyOS）";
    return {
      family: brandFamily,
      label: brandName,
      autostartPath:
        "路径：系统设置 → 应用 → 应用启动管理 → 找到「广工课表」关闭自动管理，勾选「允许自启动 + 允许后台活动」。",
      islandGroupTitle: hasNativeLive
        ? `二、开启系统实时通知（${brandName}）`
        : `二、横幅提醒说明（${brandName}）`,
      islandTitle: hasNativeLive ? "开启实时通知权限" : "开启锁屏与顶部横幅通知",
      islandTag: hasNativeLive ? "上岛必开" : "横幅必看",
      islandDesc: hasNativeLive
        ? "开启 Android 16 实时通知后，是否显示状态栏胶囊由系统 SystemUI 决定，未上岛时自动以高优先级横幅提醒。"
        : "灵动胶囊 / 实况窗暂未向个人侧载课表开放，App 会以高优先级横幅 + 锁屏通知准时提醒。",
      islandPath:
        "路径：应用通知管理 → 课程与考试焦点提醒 → 打开「横幅」与「锁屏通知」。",
      expectIsland: hasNativeLive ? "实时通知 / 横幅" : "高优先级横幅",
      supportsIsland: hasNativeLive,
      canDetectIsland: hasNativeLive,
      usePromotedIntent: hasNativeLive,
    };
  }

  if (brandFamily === "samsung") {
    const hasNativeLive = sdkInt >= 36;
    return {
      family: "samsung",
      label: "三星（One UI）",
      autostartPath:
        "路径：设置 → 应用程序 → 广工课表 → 电池 → 选择「不受限制」，防止休眠拦截提醒。",
      islandGroupTitle: hasNativeLive
        ? "二、实时通知与 Now Bar（Samsung One UI）"
        : "二、横幅提醒与锁屏日程（Samsung One UI）",
      islandTitle: hasNativeLive ? "开启实时通知权限" : "开启锁屏与横幅通知",
      islandTag: hasNativeLive ? "系统策略" : "横幅必看",
      islandDesc:
        "三星锁屏 Now Bar 原生接入三星日历日程；同步到系统日历即可在锁屏实时窗展示下节课，并联动 Galaxy Watch。",
      islandPath:
        "路径：优先推荐上方「同步到系统日历」；若仅用 App 提醒，请开启通知与不受限电池。",
      expectIsland: "Now Bar / 系统日历",
      supportsIsland: hasNativeLive,
      canDetectIsland: hasNativeLive,
      usePromotedIntent: hasNativeLive,
    };
  }

  const hasNativeLive = sdkInt >= 36;
  return {
    family: "standard",
    label: hasNativeLive ? "Android 16 设备" : "当前 Android 设备",
    autostartPath:
      "路径：若系统有后台自启动限制，请在应用详情中放行；原生 Android 如无单独自启动项，直接点下方「我已开启」确认即可。",
    islandGroupTitle: hasNativeLive ? "二、开启 Android 16 实时通知" : "二、本机提醒样式说明",
    islandTitle: hasNativeLive ? "开启实时通知（Live Updates）" : "高优先级横幅提醒",
    islandTag: hasNativeLive ? "上岛必开" : "无需开岛",
    islandDesc: hasNativeLive
      ? "开启 Android 16 公共实时通知权限后，可请求状态栏实时胶囊展示；是否显示由 SystemUI 决定。"
      : "当前系统未提供原生实时通知接口，提醒会以标准高优先级通知栏与锁屏横幅展示，无需额外设置上岛。",
    islandPath: hasNativeLive
      ? "路径：点「去开启」直达系统实时通知授权页并允许「广工课表」。"
      : "只需确保上方 4 项后台必开权限全部就绪即可准时收到提醒。",
    expectIsland: hasNativeLive ? "实时通知胶囊" : "高优先级横幅",
    supportsIsland: hasNativeLive,
    canDetectIsland: hasNativeLive,
    usePromotedIntent: hasNativeLive,
  };
}

function buildPermissionChecklistModel(status) {
  const isNative = Boolean(window.GDUTSchedule?.requestFocusStatus);
  const brand = resolveBrandGuide(status);
  const notificationsOk = Boolean(status?.notifications && status?.channelEnabled !== false);
  const exactAlarmOk = status?.exactAlarmAllowed === true;
  const batteryOk = status?.batteryUnrestricted === true;
  const autostartOk = Boolean(state.permissionGuide.autostartConfirmed);

  let islandOk = true;
  if (brand.supportsIsland) {
    if (brand.family === "xiaomi") {
      islandOk = Boolean(status?.focusQuerySucceeded && status?.permission);
    } else if (brand.canDetectIsland) {
      islandOk = status?.promotedNotificationsAllowed === true;
    } else {
      islandOk = Boolean(state.permissionGuide.islandConfirmed);
    }
  }

  const bgItems = [
    {
      key: "notifications",
      title: "允许发送通知",
      tag: "必开",
      tagTone: "must",
      ok: notificationsOk,
      critical: !notificationsOk,
      desc: notificationsOk
        ? "已允许发送通知与课程提醒通道。"
        : status?.notifications && status?.channelEnabled === false
          ? "「课程与考试焦点提醒」通知通道被关闭，请在通知设置中重新开启。"
          : "未开启通知时，课前、考试及明日课程提醒均无法弹出。",
      path: "",
      actionLabel: notificationsOk ? "已开启" : "去开启",
      manualConfirm: false,
    },
    {
      key: "exactAlarm",
      title: "允许精确闹钟提醒",
      tag: "必开",
      tagTone: "must",
      ok: exactAlarmOk,
      critical: false,
      desc: exactAlarmOk
        ? "已授权准点唤醒，课前倒计时可按分钟精确触发。"
        : "未开启时系统会把闹钟延迟合并 5–15 分钟，容易错过上课时间。",
      path: "",
      actionLabel: exactAlarmOk ? "已开启" : "去开启",
      manualConfirm: false,
    },
    {
      key: "battery",
      title: "后台电池无限制（忽略省电优化）",
      tag: "必开",
      tagTone: "must",
      ok: batteryOk,
      critical: false,
      desc: batteryOk
        ? "已加入电池白名单，锁屏息屏待机期间不会被系统冻结。"
        : "受电池优化限制，待机一段时间后系统会拦截后台定时唤醒。",
      path: "",
      actionLabel: batteryOk ? "已开启" : "一键放行",
      manualConfirm: false,
    },
    {
      key: "autostart",
      title: "允许后台自启动（防划掉 / 重启）",
      tag: "必开",
      tagTone: "must",
      ok: autostartOk,
      critical: false,
      desc: autostartOk
        ? "已确认开启自启动；划掉多任务卡片或重启手机后仍会自动恢复提醒。"
        : "未开启时，划掉后台或重启手机后系统会拦截闹钟；系统无法自动检测，去开启后请点下方确认。",
      path: brand.autostartPath,
      actionLabel: autostartOk ? "已确认" : "去开启",
      manualConfirm: true,
    },
  ];

  const islandItem = {
    key: "island",
    title: brand.islandTitle,
    tag: brand.islandTag,
    tagTone: brand.supportsIsland ? "warn" : "neutral",
    ok: islandOk,
    infoOnly: !brand.supportsIsland,
    critical: false,
    desc: brand.islandDesc,
    path: brand.islandPath,
    actionLabel: !brand.supportsIsland
      ? "查看通知"
      : islandOk
        ? brand.canDetectIsland
          ? "已开启"
          : "已确认"
        : "去开启",
    manualConfirm: brand.supportsIsland && !brand.canDetectIsland,
  };

  let level = "ok";
  let pill = "全部就绪";
  let bannerTitle = "";
  let bannerSub = "";

  if (!isNative) {
    level = "neutral";
    pill = status?.conclusionLabel || "浏览器预览";
  } else if (!notificationsOk) {
    level = "err";
    pill = "无法推送";
    bannerTitle = "通知权限未开启，所有提醒均不会弹出";
    bannerSub = "请先允许「广工课表」发送通知。";
  } else {
    const missing = [];
    if (!exactAlarmOk) missing.push("精确闹钟");
    if (!batteryOk) missing.push("电池无限制");
    if (!autostartOk) missing.push("后台自启动");
    if (missing.length > 0) {
      level = "warn";
      pill = "后台可能漏推";
      bannerTitle = `还差 ${missing.join("、")}，不打开 App 可能收不到提醒`;
      bannerSub = "4 项后台必开权限全部放行后即可稳定静默推送。";
    } else if (brand.supportsIsland && brand.canDetectIsland && !islandOk) {
      level = "warn";
      pill = "仅普通横幅";
      bannerTitle = `4 项后台已全开，但${brand.family === "coloros" ? "流体云 / 实时通知" : brand.family === "xiaomi" ? "焦点通知" : "实时通知"}未开启`;
      bannerSub = "当前会退回普通通知栏提醒，开启后即可顶部上岛。";
    } else if (brand.supportsIsland && !brand.canDetectIsland && !islandOk) {
      level = "warn";
      pill = "待确认上岛";
      bannerTitle = "4 项后台已全开，建议再确认一次原子通知开关";
      bannerSub = "点击查看 OriginOS 原子通知路径并确认。";
    }
  }

  const pendingItems = [...bgItems, islandItem].filter(
    (item) => !item.infoOnly && !item.ok,
  );
  const expectLabel =
    brand.supportsIsland && (!brand.canDetectIsland || islandOk)
      ? brand.expectIsland
      : "高优先级横幅";

  return {
    isNative,
    brand,
    bgItems,
    islandItem,
    pendingItems,
    level,
    pill,
    bannerTitle,
    bannerSub,
    expectLabel,
  };
}

function renderPermissionItemHtml(item, { compact = false } = {}) {
  const iconClass = item.infoOnly
    ? "is-info"
    : item.ok
      ? "is-ok"
      : item.critical
        ? "is-err"
        : "is-warn";
  const iconText = item.infoOnly ? "i" : item.ok ? "✓" : "!";
  const cardClass = item.infoOnly || item.ok
    ? ""
    : item.critical
      ? " is-critical"
      : " is-pending";
  const tagClass =
    item.tagTone === "must"
      ? "is-must"
      : item.tagTone === "warn"
        ? "is-warn"
        : "is-neutral";
  const btnClass = item.ok && !item.infoOnly ? "perm-action-btn is-done" : "perm-action-btn";
  const pathHtml =
    !compact && item.path
      ? `<div class="perm-path-box">${escapeHtml(item.path)}</div>`
      : "";
  const confirmHtml =
    item.manualConfirm && !item.ok
      ? `<div class="perm-confirm-row">
          <button class="text-button perm-confirm-btn" type="button" data-perm-confirm="${escapeHtml(item.key)}">
            我已在系统里开启 → 标记完成
          </button>
        </div>`
      : item.manualConfirm && item.ok
        ? `<div class="perm-confirm-row">
            <button class="text-button perm-confirm-btn is-muted" type="button" data-perm-reset="${escapeHtml(item.key)}">
              重新设为待确认
            </button>
          </div>`
        : "";

  return `<div class="perm-item${cardClass}">
    <div class="perm-item-top">
      <div class="perm-item-main">
        <span class="perm-state-dot ${iconClass}" aria-hidden="true">${iconText}</span>
        <div class="perm-item-copy">
          <div class="perm-item-title-row">
            <strong>${escapeHtml(item.title)}</strong>
            ${item.tag ? `<span class="perm-mini-tag ${tagClass}">${escapeHtml(item.tag)}</span>` : ""}
          </div>
          <p>${escapeHtml(item.desc)}</p>
        </div>
      </div>
      <button class="${btnClass}" type="button" data-perm-action="${escapeHtml(item.key)}">
        ${escapeHtml(item.actionLabel)}
      </button>
    </div>
    ${pathHtml}
    ${confirmHtml}
  </div>`;
}

function resolveIslandRecommendation(status) {
  const brand = resolveBrandGuide(status);
  const sdkInt = Number(status?.sdkInt || 0);
  const androidRelease = status?.androidRelease || (sdkInt > 0 ? `API ${sdkInt}` : "");
  const modelText = [status?.brand || status?.manufacturer || "", status?.model || ""]
    .filter(Boolean)
    .join(" ")
    .trim();
  const osSuffix = androidRelease ? ` · Android ${androidRelease}` : "";
  const detectLabel = modelText
    ? `已识别：${brand.label}（${modelText}${osSuffix}）`
    : `已识别：${brand.label}${osSuffix}`;

  if (brand.family === "xiaomi" && brand.supportsIsland) {
    return {
      brand,
      recommended: "native",
      detectLabel,
      expectLabel: "小米超级岛全程倒计时",
      nativeTitle: "App 原生小米超级岛",
      nativeDesc:
        "检测到本机支持 HyperOS 3 超级岛，开启焦点通知与后台权限后，课前倒计时、考试和明日课程将常驻状态栏顶部。",
      nativeBullets: ["原生超级岛", "课前实时倒计时", "考试/明日课上岛"],
      calendarTitle: "同步到小米日历",
      calendarDesc:
        "额外把课程与考试写进小米日历，方便小米手环 / 手表同步查看与系统日程备份。",
      calendarBullets: ["联动手环/手表", "不怕杀后台"],
      bridgeTitle: "",
      bridgeSub: "",
    };
  }

  if (brand.family === "coloros" && sdkInt >= 36) {
    return {
      brand,
      recommended: "native",
      detectLabel,
      expectLabel: "ColorOS 流体云胶囊",
      nativeTitle: "App 原生流体云推送",
      nativeDesc:
        "ColorOS 16（Android 16）支持原生实时通知，开启权限后课前进度与考试提醒可直接投射到流体云胶囊。",
      nativeBullets: ["原生流体云", "课前倒计时胶囊"],
      calendarTitle: "同步到系统日历",
      calendarDesc:
        "若不想单独配置后台自启动，也可直接同步到 OPPO 日历，由系统日历接管准点提醒。",
      calendarBullets: ["免后台配置", "系统日历接管"],
      bridgeTitle: "",
      bridgeSub: "",
    };
  }

  if (brand.family === "standard" && sdkInt >= 36) {
    return {
      brand,
      recommended: "native",
      detectLabel,
      expectLabel: "Android 16 实时通知胶囊",
      nativeTitle: "App 原生实时通知（Live Updates）",
      nativeDesc:
        "当前 Android 16 系统支持公共实时通知胶囊，开启实时通知权限即可在状态栏显示课前提醒。",
      nativeBullets: ["原生实时胶囊", "支持倒计时进度"],
      calendarTitle: "同步到系统日历",
      calendarDesc:
        "将剩余课程与考试同步进系统日历，作为跨设备与穿戴设备的双保险提醒。",
      calendarBullets: ["跨设备同步", "不怕杀后台"],
      bridgeTitle: "",
      bridgeSub: "",
    };
  }

  if (brand.family === "originos") {
    return {
      brand,
      recommended: "calendar",
      detectLabel,
      expectLabel: "vivo 原子岛 + 锁屏日程",
      nativeTitle: "App 本地横幅推送",
      nativeDesc:
        "国行 OriginOS 未向未上架应用开放原子岛实时通知开关，App 自身仅能发送高优先级横幅与锁屏通知。",
      nativeBullets: ["需开 4 项后台权限", "仅普通横幅"],
      calendarTitle: "同步到 vivo 日历（推荐上原子岛）",
      calendarDesc:
        "vivo 自带日历拥有系统白名单，写入课程和考试后，到点可直接触发原子岛与锁屏日程，且不怕后台被杀。",
      calendarBullets: ["支持原子岛", "不怕杀后台", "一键可清空"],
      bridgeTitle: "vivo 原子岛推荐方案：系统日历同步",
      bridgeSub:
        "国行 OriginOS 限制第三方直接上岛；开启上方「同步到系统日历」，即可借自带日历触发原子岛与锁屏日程。",
    };
  }

  if (brand.family === "huawei" || brand.family === "honor") {
    const osLabel = brand.family === "honor" ? "荣耀灵动胶囊" : "华为实况窗";
    return {
      brand,
      recommended: "calendar",
      detectLabel,
      expectLabel: `${osLabel} / 系统日历提醒`,
      nativeTitle: "App 本地横幅推送",
      nativeDesc: `${osLabel}暂未向个人侧载课表开放，App 自身仅能以高优先级横幅和锁屏通知提醒。`,
      nativeBullets: ["需手动放行启动管理", "仅普通横幅"],
      calendarTitle: "同步到系统日历（推荐上实况提醒）",
      calendarDesc:
        "借手机自带日历触发系统原生提醒、锁屏日程与胶囊，并自动同步到华为 / 荣耀手表手环。",
      calendarBullets: ["系统日历白名单", "联动手表手环", "不怕杀后台"],
      bridgeTitle: `${brand.label}推荐方案：系统日历同步`,
      bridgeSub: `系统限制第三方直接上${osLabel}；开启上方「同步到系统日历」，即可借自带日历触发原生提醒。`,
    };
  }

  if (brand.family === "samsung") {
    return {
      brand,
      recommended: "calendar",
      detectLabel,
      expectLabel: "锁屏 Now Bar + 系统日历",
      nativeTitle: "App 本地通知推送",
      nativeDesc: "由 App 后台闹钟推送通知，需在电池设置中设为「不受限制」防止休眠拦截。",
      nativeBullets: ["App 独立提醒", "高优先级横幅"],
      calendarTitle: "同步到三星日历（推荐上 Now Bar）",
      calendarDesc:
        "三星锁屏底部 Now Bar 原生接入三星日历日程，写入后可直接在锁屏实时窗查看下节课并联动手表。",
      calendarBullets: ["原生 Now Bar", "联动 Galaxy Watch", "免杀后台"],
      bridgeTitle: "三星 One UI 推荐方案：系统日历同步",
      bridgeSub:
        "同步到三星日历即可在锁屏 Now Bar 直接看到下节课，且无需担心后台休眠漏推。",
    };
  }

  return {
    brand,
    recommended: "calendar",
    detectLabel,
    expectLabel: "系统日历强提醒",
    nativeTitle: "App 后台高优先级横幅",
    nativeDesc:
      "当前系统版本不支持第三方应用直接上灵动岛，开启后台 4 项权限后可准点接收横幅与锁屏通知。",
    nativeBullets: ["每日 18:00 明日课", "高优先级横幅"],
    calendarTitle: "同步到系统日历（推荐省心提醒）",
    calendarDesc:
      "由手机自带日历接管课前与考试提醒，免去繁琐后台保活配置，同时可联动系统日程卡片与穿戴设备。",
    calendarBullets: ["彻底防漏推", "免后台保活", "一键可清空"],
    bridgeTitle: "推荐尝试：同步到系统日历",
    bridgeSub:
      "当前系统版本无法由 App 直接上岛；开启上方「同步到系统日历」由系统日历接管提醒，彻底防杀后台漏推。",
  };
}

function getEffectiveDeliveryMode(status = state.focusStatus) {
  if (
    state.permissionGuide.deliveryMode === "calendar" ||
    state.permissionGuide.deliveryMode === "native"
  ) {
    return state.permissionGuide.deliveryMode;
  }
  return resolveIslandRecommendation(status).recommended;
}

function renderPermissionGuideUi(status) {
  const model = buildPermissionChecklistModel(status);
  const rec = resolveIslandRecommendation(status);
  const effectiveMode = getEffectiveDeliveryMode(status);
  const calSyncedTotal = Number(state.calendarSync?.status?.syncedTotal || 0);
  const calPrimaryReady = effectiveMode === "calendar" && calSyncedTotal > 0;

  if (elements.focusSupport) {
    if (calPrimaryReady) {
      elements.focusSupport.classList.toggle("ready", true);
      elements.focusSupport.classList.toggle("is-warn", false);
      elements.focusSupport.classList.toggle("is-error", false);
      elements.focusSupport.textContent = "日历主通道";
    } else {
      elements.focusSupport.classList.toggle("ready", model.level === "ok");
      elements.focusSupport.classList.toggle("is-warn", model.level === "warn");
      elements.focusSupport.classList.toggle("is-error", model.level === "err");
      elements.focusSupport.textContent = model.pill;
    }
  }

  if (elements.minePermissionBanner) {
    if (model.isNative && calPrimaryReady) {
      elements.minePermissionBanner.classList.remove("hidden", "is-error");
      elements.minePermissionBanner.classList.add("is-ok");
      elements.minePermissionBannerTitle.textContent = `已启用推荐方案：系统日历上岛（${rec.expectLabel}）`;
      elements.minePermissionBannerSub.textContent =
        state.permissionGuide.dedupNativeWhenCalendar !== false
          ? "已写入系统日历，且已自动防重复弹窗；点击右侧可随时切换方式。"
          : "已写入系统日历并保留 App 本地双提醒；点击右侧可随时切换方式。";
      if (elements.minePermissionBannerAction) {
        elements.minePermissionBannerAction.textContent = "切换方式";
        elements.minePermissionBannerAction.dataset.bannerAction = "wizard";
      }
    } else if (
      model.isNative &&
      effectiveMode === "calendar" &&
      calSyncedTotal === 0
    ) {
      elements.minePermissionBanner.classList.remove("hidden", "is-error", "is-ok");
      elements.minePermissionBannerTitle.textContent = `已识别 ${rec.brand.label}，推荐用系统日历上岛`;
      elements.minePermissionBannerSub.textContent =
        "点右侧一键选择或直接同步到系统日历，即可触发系统原生提醒与上岛。";
      if (elements.minePermissionBannerAction) {
        elements.minePermissionBannerAction.textContent = "立即配置";
        elements.minePermissionBannerAction.dataset.bannerAction = "wizard";
      }
    } else {
      const showBanner = Boolean(model.isNative && model.bannerTitle);
      elements.minePermissionBanner.classList.toggle("hidden", !showBanner);
      elements.minePermissionBanner.classList.remove("is-ok");
      elements.minePermissionBanner.classList.toggle("is-error", model.level === "err");
      if (showBanner) {
        elements.minePermissionBannerTitle.textContent = model.bannerTitle;
        elements.minePermissionBannerSub.textContent = model.bannerSub;
        if (elements.minePermissionBannerAction) {
          elements.minePermissionBannerAction.textContent = "去修复";
          elements.minePermissionBannerAction.dataset.bannerAction = "permissions";
        }
      }
    }
  }

  if (elements.focusBgProgress && elements.focusBgChecklist) {
    const doneCount = model.bgItems.filter((item) => item.ok).length;
    elements.focusBgProgress.textContent = `${doneCount} / ${model.bgItems.length} 已就绪`;
    elements.focusBgChecklist.innerHTML = model.bgItems
      .map((item) => renderPermissionItemHtml(item))
      .join("");
  }

  if (elements.focusIslandGroupTitle) {
    elements.focusIslandGroupTitle.textContent = model.brand.islandGroupTitle;
  }
  if (elements.focusIslandProgress && elements.focusIslandChecklist) {
    elements.focusIslandProgress.textContent = model.islandItem.infoOnly
      ? "已适配"
      : model.islandItem.ok
        ? "已就绪"
        : "待开启";
    elements.focusIslandChecklist.innerHTML = renderPermissionItemHtml(model.islandItem);
  }

  if (elements.focusTestExpect) {
    elements.focusTestExpect.textContent = model.expectLabel;
  }

  if (elements.focusCalendarBridge) {
    const recommendCalendarBridge =
      rec.recommended === "calendar" && !calPrimaryReady;
    elements.focusCalendarBridge.classList.toggle("hidden", !recommendCalendarBridge);
    if (recommendCalendarBridge) {
      if (elements.focusCalendarBridgeTitle) {
        elements.focusCalendarBridgeTitle.textContent =
          rec.bridgeTitle || "系统日历推荐方案";
      }
      if (elements.focusCalendarBridgeSub) {
        elements.focusCalendarBridgeSub.textContent =
          rec.bridgeSub ||
          "开启上方「同步到系统日历」，即可借自带日历触发系统原生提醒。";
      }
    }
  }
  if (elements.focusCard) {
    elements.focusCard.classList.toggle("is-primary-route", effectiveMode === "native");
  }
  renderCalendarSyncCard();
  if (
    elements.islandWizardDialog &&
    !elements.islandWizardDialog.classList.contains("hidden")
  ) {
    renderIslandWizardDialog();
  }

  renderPermissionGuideDialogContent(model);
}

function renderPermissionGuideDialogContent(model) {
  if (!elements.permissionGuideList) return;
  if (elements.permissionGuideNote) {
    elements.permissionGuideNote.textContent = `已按你的 ${model.brand.label} 匹配对应系统开关；去系统开启后返回本页会自动刷新状态。`;
  }
  if (model.pendingItems.length === 0) {
    elements.permissionGuideSubtitle.textContent =
      "所有推荐权限均已开启，现在可以安心在后台接收课前与考试提醒。";
    elements.permissionGuideList.innerHTML = `<div class="perm-all-done">
      <strong>全部配置已完成</strong>
      <p>不打开 App、锁屏或重启手机后也会按时弹出提醒。</p>
    </div>`;
    if (elements.permissionGuideLater) {
      elements.permissionGuideLater.classList.add("hidden");
    }
    if (elements.permissionGuideDone) {
      elements.permissionGuideDone.textContent = "开始使用";
    }
    return;
  }

  elements.permissionGuideSubtitle.textContent = `检测到本机还有 ${model.pendingItems.length} 项权限待完成，配好后不打开 App 也能稳收提醒。`;
  elements.permissionGuideList.innerHTML = model.pendingItems
    .map((item) => renderPermissionItemHtml(item, { compact: false }))
    .join("");
  if (elements.permissionGuideLater) {
    elements.permissionGuideLater.classList.remove("hidden");
  }
  if (elements.permissionGuideDone) {
    elements.permissionGuideDone.textContent = "我已了解，开始使用";
  }
}

function openPermissionGuideDialog() {
  if (!elements.permissionGuideDialog) return;
  if (state.focusStatus) {
    renderPermissionGuideDialogContent(buildPermissionChecklistModel(state.focusStatus));
  }
  openDialog(elements.permissionGuideDialog);
  refreshFocusStatus();
}

function renderIslandWizardDialog() {
  if (!elements.islandWizardDialog) return;
  const rec = resolveIslandRecommendation(state.focusStatus);
  const draft =
    state.wizardDraftMode === "calendar" || state.wizardDraftMode === "native"
      ? state.wizardDraftMode
      : getEffectiveDeliveryMode(state.focusStatus);
  state.wizardDraftMode = draft;

  if (elements.islandWizardDetectText) {
    elements.islandWizardDetectText.textContent = rec.detectLabel;
  }
  if (elements.wizardNativeTitle) elements.wizardNativeTitle.textContent = rec.nativeTitle;
  if (elements.wizardNativeDesc) elements.wizardNativeDesc.textContent = rec.nativeDesc;
  if (elements.wizardNativeBullets) {
    elements.wizardNativeBullets.innerHTML = rec.nativeBullets
      .map((item) => `<span class="wizard-bullet-pill">${escapeHtml(item)}</span>`)
      .join("");
  }
  if (elements.wizardNativeTag) {
    const recNative = rec.recommended === "native";
    elements.wizardNativeTag.textContent = recNative ? "本机推荐" : "可选方案";
    elements.wizardNativeTag.classList.toggle("is-recommended", recNative);
  }

  if (elements.wizardCalendarTitle) elements.wizardCalendarTitle.textContent = rec.calendarTitle;
  if (elements.wizardCalendarDesc) elements.wizardCalendarDesc.textContent = rec.calendarDesc;
  if (elements.wizardCalendarBullets) {
    elements.wizardCalendarBullets.innerHTML = rec.calendarBullets
      .map((item) => `<span class="wizard-bullet-pill">${escapeHtml(item)}</span>`)
      .join("");
  }
  if (elements.wizardCalendarTag) {
    const recCal = rec.recommended === "calendar";
    elements.wizardCalendarTag.textContent = recCal ? "本机推荐" : "可选备份";
    elements.wizardCalendarTag.classList.toggle("is-recommended", recCal);
  }

  const selectNative = draft === "native";
  if (elements.wizardOptNative) {
    elements.wizardOptNative.classList.toggle("is-selected", selectNative);
    elements.wizardOptNative.setAttribute("aria-checked", selectNative ? "true" : "false");
  }
  if (elements.wizardOptCalendar) {
    elements.wizardOptCalendar.classList.toggle("is-selected", !selectNative);
    elements.wizardOptCalendar.setAttribute("aria-checked", !selectNative ? "true" : "false");
  }

  const dedupOn = state.permissionGuide.dedupNativeWhenCalendar !== false;
  if (elements.wizardDedupRow) {
    elements.wizardDedupRow.classList.toggle("hidden", selectNative);
  }
  if (elements.wizardDedupToggle) {
    elements.wizardDedupToggle.classList.toggle("is-on", dedupOn);
    elements.wizardDedupToggle.setAttribute("aria-checked", dedupOn ? "true" : "false");
  }

  if (elements.islandWizardApply) {
    elements.islandWizardApply.textContent = selectNative
      ? "前往开启原生上岛权限"
      : "一键同步到系统日历";
  }
}

function openIslandWizardDialog({ subtitle = "" } = {}) {
  if (!elements.islandWizardDialog) return;
  state.wizardDraftMode = getEffectiveDeliveryMode(state.focusStatus);
  if (elements.islandWizardSubtitle) {
    elements.islandWizardSubtitle.textContent =
      subtitle ||
      "已根据你的机型与系统版本自动推荐最佳方案，之后随时可在「我的」页切换。";
  }
  renderIslandWizardDialog();
  openDialog(elements.islandWizardDialog);
  refreshFocusStatus();
}

function markDeliveryWizardSeen() {
  state.permissionGuide.firstSyncPrompted = true;
  state.permissionGuide.deliveryWizardVersion = DELIVERY_WIZARD_VERSION;
  savePermissionGuideState();
}

function applyIslandWizardChoice() {
  const chosen =
    state.wizardDraftMode === "calendar" ? "calendar" : "native";
  state.permissionGuide.deliveryMode = chosen;
  markDeliveryWizardSeen();
  closeDialog(elements.islandWizardDialog);

  if (chosen === "calendar") {
    syncFocusSchedule({ skipCalendarAutoSync: true });
    if (state.view !== "mine") {
      setView("mine");
    }
    renderPermissionGuideUi(state.focusStatus);
    syncCurrentScheduleToCalendar();
    return;
  }

  syncFocusSchedule({ skipCalendarAutoSync: true });
  renderPermissionGuideUi(state.focusStatus);
  openPermissionGuideDialog();
}

let upgradeWizardCheckScheduled = false;

function maybePromptIslandWizard({ trigger = "first-sync" } = {}) {
  if (!window.GDUTSchedule?.requestFocusStatus) return;
  if (!state.courses.length) return;
  if (
    trigger === "upgrade" &&
    state.permissionGuide.deliveryWizardVersion >= DELIVERY_WIZARD_VERSION
  ) {
    return;
  }
  if (
    trigger === "first-sync" &&
    state.permissionGuide.firstSyncPrompted &&
    state.permissionGuide.deliveryWizardVersion >= DELIVERY_WIZARD_VERSION
  ) {
    return;
  }

  refreshFocusStatus({
    onReady(status) {
      if (state.permissionGuide.deliveryWizardVersion >= DELIVERY_WIZARD_VERSION) return;
      const model = buildPermissionChecklistModel(status);
      const rec = resolveIslandRecommendation(status);
      const calSyncedTotal = Number(state.calendarSync?.status?.syncedTotal || 0);

      // Existing users who already have their recommended native island fully configured
      // or already synced system calendar should not be interrupted by a popup.
      if (
        trigger === "upgrade" &&
        rec.recommended === "native" &&
        model.pendingItems.length === 0
      ) {
        if (!state.permissionGuide.deliveryMode) {
          state.permissionGuide.deliveryMode = "native";
        }
        markDeliveryWizardSeen();
        renderPermissionGuideUi(status);
        return;
      }
      if (trigger === "upgrade" && calSyncedTotal > 0) {
        if (!state.permissionGuide.deliveryMode) {
          state.permissionGuide.deliveryMode = "calendar";
        }
        markDeliveryWizardSeen();
        renderPermissionGuideUi(status);
        return;
      }
      if (document.querySelector(".dialog-backdrop:not(.hidden)")) return;

      markDeliveryWizardSeen();
      const subtitle =
        trigger === "upgrade"
          ? `新版本新增「系统日历上岛」与机型智能匹配；已识别本机为 ${rec.brand.label}，推荐下方高亮方案。`
          : "课表已同步完成！已按你的机型与系统版本自动推荐最适合的上岛与推送方式。";
      openIslandWizardDialog({ subtitle });
    },
  });
}

function maybePromptFirstSyncPermissionGuide() {
  maybePromptIslandWizard({ trigger: "first-sync" });
}

function triggerPermissionAction(key) {
  const api = window.GDUTSchedule;
  if (!api) {
    toast("系统权限设置仅在 Android App 内生效");
    return;
  }
  try {
    let opened = false;
    if (key === "notifications") {
      opened = Boolean(
        api.requestNotificationPermission
          ? api.requestNotificationPermission()
          : api.openFocusSettings?.(),
      );
      if (opened) state.pendingPermissionReturn = true;
      toast(opened ? "请在系统页面允许「广工课表」发送通知" : "无法打开系统通知设置");
      return;
    }
    if (key === "exactAlarm") {
      opened = Boolean(api.openExactAlarmSettings?.());
      if (opened) state.pendingPermissionReturn = true;
      toast(opened ? "请在系统页面允许「闹钟和提醒」" : "无法打开精确提醒设置");
      return;
    }
    if (key === "battery") {
      opened = Boolean(api.openBatterySettings?.());
      if (opened) state.pendingPermissionReturn = true;
      toast(opened ? "请在弹窗或设置中选择「允许 / 不受限制」" : "无法打开电池设置");
      return;
    }
    if (key === "autostart") {
      opened = Boolean(api.openBackgroundSettings?.());
      if (opened) state.pendingPermissionReturn = true;
      toast(opened ? "开启「允许自启动」后返回本页点「标记完成」" : "无法打开自启动设置");
      return;
    }
    if (key === "island") {
      const model = buildPermissionChecklistModel(state.focusStatus);
      opened = Boolean(
        model.brand.usePromotedIntent && api.openPromotedNotificationSettings
          ? api.openPromotedNotificationSettings()
          : api.openFocusSettings?.(),
      );
      if (opened) state.pendingPermissionReturn = true;
      toast(
        opened
          ? model.brand.family === "coloros"
            ? "请开启「流体云 / 实时通知」开关"
            : model.brand.family === "xiaomi"
              ? "请开启「焦点通知」开关"
              : "已打开系统通知设置"
          : "无法打开系统通知设置",
      );
    }
  } catch {
    state.pendingPermissionReturn = false;
    toast("无法打开对应系统设置页面");
  }
}

function handlePermissionChecklistClick(event) {
  const actionBtn = event.target.closest("[data-perm-action]");
  if (actionBtn) {
    triggerPermissionAction(actionBtn.dataset.permAction);
    return;
  }
  const confirmBtn = event.target.closest("[data-perm-confirm]");
  if (confirmBtn) {
    const key = confirmBtn.dataset.permConfirm;
    if (key === "autostart") state.permissionGuide.autostartConfirmed = true;
    if (key === "island") state.permissionGuide.islandConfirmed = true;
    savePermissionGuideState();
    if (state.focusStatus) renderPermissionGuideUi(state.focusStatus);
    toast("已标记开启；可用下方「发送测试提醒」检查效果");
    return;
  }
  const resetBtn = event.target.closest("[data-perm-reset]");
  if (resetBtn) {
    const key = resetBtn.dataset.permReset;
    if (key === "autostart") state.permissionGuide.autostartConfirmed = false;
    if (key === "island") state.permissionGuide.islandConfirmed = false;
    savePermissionGuideState();
    if (state.focusStatus) renderPermissionGuideUi(state.focusStatus);
  }
}

const FOCUS_SCENE_META = {
  course: { buttonLabel: "发送课前测试" },
  exam: { buttonLabel: "发送考试测试" },
  tomorrow: { buttonLabel: "发送明日测试" },
};

function setFocusTestScene(scene) {
  const next = FOCUS_SCENE_META[scene] ? scene : "course";
  state.focusTestScene = next;
  if (elements.focusSceneControl) {
    for (const btn of elements.focusSceneControl.querySelectorAll("[data-focus-scene]")) {
      const selected = btn.dataset.focusScene === next;
      btn.classList.toggle("is-selected", selected);
      btn.setAttribute("aria-selected", selected ? "true" : "false");
    }
  }
  if (elements.focusTest) {
    elements.focusTest.textContent = FOCUS_SCENE_META[next].buttonLabel;
  }
}

function renderFocusStatus(status) {
  if (!status) return;
  state.focusStatus = status;
  const vendorMode = status.vendorMode || "standard";
  const xiaomi = vendorMode === "xiaomi";
  const fallbackConclusion = status.conclusionLabel || "";

  renderPermissionGuideUi(status);

  elements.focusAppVersion.textContent = status.appVersion || "未知版本";

  const device = [status.manufacturer, status.brand, status.model]
    .filter((value, index, values) => value && values.indexOf(value) === index)
    .join(" / ");
  elements.focusDevice.textContent = [
    device || "未知机型",
    status.androidRelease ? `Android ${status.androidRelease} (SDK ${status.sdkInt})` : "",
  ]
    .filter(Boolean)
    .join(" · ");

  elements.focusProtocol.textContent = xiaomi
    ? status.protocol >= 3
      ? `OS3 (${status.protocol})，支持超级岛模板`
      : status.protocol > 0
        ? `OS${status.protocol}，不支持超级岛`
        : "未读取到（0）"
    : "小米专用协议，当前机型不适用";

  elements.focusIslandFeature.textContent =
    !xiaomi
      ? "由当前厂商 SystemUI 决定"
      : status.islandQuerySucceeded === false
      ? "读取失败"
      : status.islandFeature === true
        ? "persist.sys.feature.island = true"
        : status.islandFeature === false
          ? "persist.sys.feature.island = false"
          : "未知";

  elements.focusPermission.textContent =
    !xiaomi
      ? status.sdkInt >= 36
        ? status.promotedNotificationsAllowed === true
          ? "Android promoted ongoing 已允许"
          : status.promotedNotificationsAllowed === false
            ? "Android promoted ongoing 未允许"
            : "Android 实时通知权限读取失败"
        : vendorMode === "originos"
          ? "OriginOS 原子通知字段（场景与系统决定能否上岛）"
          : "当前系统不提供原生实时通知权限"
      : status.focusQuerySucceeded === false
      ? `读取失败 (${status.focusQueryState || "query-failed"}${status.focusQueryError ? `: ${status.focusQueryError}` : ""})`
      : status.permission
        ? "canShowFocus = true"
        : "canShowFocus = false";

  elements.focusCustomPermission.textContent =
    !xiaomi
      ? "不适用"
      : status.customFocusQuerySucceeded === false
      ? `未开放 (${status.customFocusQueryState || "query-failed"}${status.customFocusQueryError ? `: ${status.customFocusQueryError}` : ""})`
      : status.customFocusAllowed === true
        ? "canCustomFocus = true"
        : "canCustomFocus = false";

  elements.focusTemplate.textContent =
    status.focusTemplate === "param_v2"
      ? "小米超级岛 param_v2（v1.7 同款写法）"
      : status.focusTemplate === "originos-live-update"
        ? "OriginOS 6 原生 Live Update（API 36）"
      : status.focusTemplate === "originos-superx"
        ? "OriginOS notification.superx（官方字段，需场景/合作）"
        : status.focusTemplate === "coloros-live-update"
          ? "ColorOS 原生 Live Update（API 36）"
      : status.focusTemplate === "native-live-updates"
        ? "原生 Live Updates（API 36）"
        : status.focusTemplate === "standard-notification"
          ? "普通高优先级通知"
          : status.focusTemplate || "未知";

  elements.focusChannel.textContent = !status.notifications
    ? "通知总开关未开启"
    : status.channelEnabled === false
      ? "课程通道已关闭"
      : `${status.channel || "上课焦点提醒"} 可用`;

  elements.focusExactAlarm.textContent =
    status.exactAlarmAllowed === false
      ? "未授权，提醒可能延迟"
      : status.exactAlarmAllowed === true
        ? "已允许精确提醒"
        : "系统版本无需单独授权";

  elements.focusBattery.textContent =
    status.batteryUnrestricted === true
      ? "已允许后台运行"
      : status.batteryUnrestricted === false
        ? "受电池优化限制"
        : "未知";

  elements.focusTestState.textContent =
    status.testNotificationActive === true
      ? "测试通知仍在通知栏；请检查缩小岛与展开岛的自定义内容"
      : "测试通知已收起或已消失";

  const nextEventLabels = {
    course: "课程",
    "exam-day": "考试",
    "exam-soon": "考试",
    "course-day": "明日课程",
  };
  elements.focusNext.textContent = status.nextEvent
    ? `${new Date(status.nextEvent.notifyAt || status.nextEvent.startAt).toLocaleString("zh-CN")} · ${
        nextEventLabels[status.nextEvent.kind] || "提醒"
      } · ${status.nextEvent.content}`
    : "没有尚未结束的课程、考试或次日课程提醒";
  elements.focusNotice.textContent = status.notice || fallbackConclusion;
}

let focusRequestSeq = 0;

function refreshFocusStatus({ onReady } = {}) {
  const api = window.GDUTSchedule;
  if (!api?.requestFocusStatus) {
    const previewStatus = {
      supported: false,
      ready: false,
      vendorMode: "standard",
      brandFamily: "standard",
      conclusionLabel: "浏览器预览环境",
      protocol: 0,
      permission: false,
      notifications: false,
      channelEnabled: true,
      exactAlarmAllowed: false,
      batteryUnrestricted: false,
      islandFeature: null,
      islandQuerySucceeded: false,
      focusQuerySucceeded: false,
      appVersion: "浏览器预览",
      nextEvent: null,
      notice: "厂商灵动岛/实时通知适配仅在 Android App 内生效。",
    };
    renderFocusStatus(previewStatus);
    onReady?.(previewStatus);
    return;
  }

  focusRequestSeq = (focusRequestSeq + 1) % 1000;
  const requestId = `focus-${Date.now()}${String(focusRequestSeq).padStart(3, "0")}`;
  let timeoutId = null;
  const listener = (event) => {
    if (event.detail?.requestId !== requestId) return;
    clearTimeout(timeoutId);
    window.removeEventListener("gdut-focus-status", listener);
    renderFocusStatus(event.detail);
    onReady?.(event.detail);
  };
  window.addEventListener("gdut-focus-status", listener);
  timeoutId = window.setTimeout(() => {
    window.removeEventListener("gdut-focus-status", listener);
    if (!state.focusStatus) {
      renderFocusStatus({
        supported: false,
        ready: false,
        vendorMode: "standard",
        brandFamily: "standard",
        conclusionLabel: "状态读取超时",
        notifications: false,
        channelEnabled: false,
        exactAlarmAllowed: false,
        batteryUnrestricted: false,
        notice: "读取系统权限状态超时，请切换页面或重新打开 App 重试。",
      });
    }
  }, 10_000);
  try {
    api.requestFocusStatus(requestId);
  } catch {
    clearTimeout(timeoutId);
    window.removeEventListener("gdut-focus-status", listener);
  }
}

function renderAccount() {
  const hasData = state.courses.length > 0;
  const signedIn =
    state.authenticated ||
    state.schoolCourses.length > 0 ||
    state.examAuthenticated ||
    state.gradeAuthenticated;
  elements.accountStatus.textContent = signedIn ? "学校教务已连接" : "未连接学校教务";
  elements.syncStatus.classList.toggle("ready", signedIn);
  elements.loginBtn.textContent = signedIn ? "重新登录学校教务" : "连接学校教务";
  elements.lastSync.textContent =
    hasData && state.fetchedAt
      ? `最近同步：${new Date(state.fetchedAt).toLocaleString("zh-CN")}`
      : "尚未同步课表。";
  elements.clearData.disabled =
    !hasData &&
    !state.exams.length &&
    !state.grades.length &&
    !state.tasks.length &&
    !state.customCourseRules.length &&
    state.backgroundSettings?.type === "default";
  elements.mineError.textContent = state.error;
}

function updateFocusWeekChip() {
  for (const button of elements.focusWeekStrip.querySelectorAll("[data-week]")) {
    const active = Number(button.dataset.week) === state.selectedWeek;
    button.classList.toggle("active", active);
    button.setAttribute("aria-current", active ? "true" : "false");
  }
}

function mondayForDisplayWeek(week) {
  const anchoredMonday = mondayForWeek(week);
  if (anchoredMonday) {
    return new Date(
      anchoredMonday.getFullYear(),
      anchoredMonday.getMonth(),
      anchoredMonday.getDate(),
    );
  }
  const monday = new Date(SEMESTER_START_MONDAY);
  monday.setDate(monday.getDate() + (Number(week || 1) - 1) * 7);
  return monday;
}

function weekDayMetadata(week) {
  const weekdays = ["一", "二", "三", "四", "五", "六", "日"];
  const monday = mondayForDisplayWeek(week);
  const todayKey = localDateKey(new Date());
  return weekdays.map((day, index) => {
    const date = new Date(
      monday.getFullYear(),
      monday.getMonth(),
      monday.getDate() + index,
    );
    const dateKey = localDateKey(date);
    return {
      day,
      date,
      dateKey,
      isToday: dateKey === todayKey,
      shortDate: `${date.getMonth() + 1}/${date.getDate()}`,
    };
  });
}

function weekContainingDateKey(dateKey) {
  const target = parseDateKey(dateKey);
  if (!target) return null;
  const targetDay = new Date(
    target.getFullYear(),
    target.getMonth(),
    target.getDate(),
  );
  for (let week = 1; week <= 30; week += 1) {
    const monday = mondayForDisplayWeek(week);
    const nextMonday = new Date(
      monday.getFullYear(),
      monday.getMonth(),
      monday.getDate() + 7,
    );
    if (targetDay >= monday && targetDay < nextMonday) return week;
  }
  return null;
}

function examWeekNumbers(exams = state.exams) {
  return [
    ...new Set(
      exams
        .map((exam) => weekContainingDateKey(exam.date))
        .filter((week) => Number.isInteger(week) && week > 0),
    ),
  ].sort((left, right) => left - right);
}

function examsForDays(exams, days) {
  const dateKeys = new Set(days.map((day) => day.dateKey));
  return (exams || [])
    .filter((exam) => dateKeys.has(exam.date))
    .sort(
      (left, right) =>
        Number(left.startAt ?? Number.POSITIVE_INFINITY) -
          Number(right.startAt ?? Number.POSITIVE_INFINITY) ||
        String(left.course || "").localeCompare(String(right.course || ""), "zh-CN"),
    );
}

function renderDayHeads(metadata, examsByDate = new Map(), tasksByDate = new Map()) {
  return metadata
    .map((day) => {
      const dayExams = examsByDate.get(day.dateKey) || [];
      const dayTasks = tasksByDate.get(day.dateKey) || [];
      const examLabel = dayExams.map((exam) => exam.course).filter(Boolean).join("、");
      const taskLabel = dayTasks.map((task) => task.title).filter(Boolean).join("、");
      const titles = [
        examLabel ? `考试：${examLabel}` : "",
        taskLabel ? `DDL：${taskLabel}` : "",
      ].filter(Boolean);
      return `<div class="day-head${day.isToday ? " is-today" : ""}${dayExams.length ? " has-exam" : ""}${dayTasks.length ? " has-task" : ""}" data-date-key="${day.dateKey}"${titles.length ? ` title="${escapeHtml(titles.join(" · "))}"` : ""}><strong>周${day.day}</strong><span>${day.shortDate}</span>${dayExams.length ? `<small class="exam-day-badge" aria-label="${escapeHtml(`当天有 ${dayExams.length} 场考试`)}">${dayExams.length > 1 ? dayExams.length : "考"}</small>` : ""}${dayTasks.length ? `<small class="task-day-badge" aria-label="${escapeHtml(`当天有 ${dayTasks.length} 项截止`)}">${dayTasks.length > 1 ? `DDL×${dayTasks.length}` : "DDL"}</small>` : ""}</div>`;
    })
    .join("");
}

function courseEndForDate(course, date) {
  if (!date) return null;
  const endClock =
    PERIOD_TIMES.find((item) => item.period === Number(course.endPeriod))?.end ||
    "";
  const match = endClock.match(/^(\d{2}):(\d{2})$/);
  if (!match) return null;
  return new Date(
    date.getFullYear(),
    date.getMonth(),
    date.getDate(),
    Number(match[1]),
    Number(match[2]),
  );
}

function isCoursePast(course, date, now = new Date()) {
  const end = courseEndForDate(course, date);
  return Boolean(end && end.getTime() < now.getTime());
}

function refreshScheduleTemporalStyles() {
  const todayKey = localDateKey(new Date());
  for (const element of elements.timetableGrid.querySelectorAll("[data-date-key]")) {
    element.classList.toggle("is-today", element.dataset.dateKey === todayKey);
  }
  const now = new Date();
  for (const block of elements.timetableGrid.querySelectorAll(".course-block")) {
    const column = block.closest(".day-column");
    const date = parseDateKey(column?.dataset.dateKey);
    const endPeriod = Number(block.dataset.endPeriod);
    block.classList.toggle(
      "is-past",
      isCoursePast({ endPeriod }, date, now),
    );
  }
  for (const block of elements.timetableGrid.querySelectorAll(".exam-block")) {
    const endAt = Number(block.dataset.endAt);
    const examDate = block.dataset.examDate || "";
    const ended =
      Number.isFinite(endAt) && endAt > 0
        ? endAt <= now.getTime()
        : Boolean(examDate && examDate < todayKey);
    block.classList.toggle("is-past", ended);
  }
}

function examGridEntries(dayExams) {
  return (dayExams || [])
    .map((exam, index) => {
      const range = examPeriodRange(exam, PERIOD_TIMES);
      return range ? { exam, range, index } : null;
    })
    .filter(Boolean);
}

function stackCardMeta(stackIndex, stackSize, kind, name) {
  if (!Number.isInteger(stackIndex) || stackSize < 2) {
    return { className: "", attrs: "" };
  }
  const front = stackIndex === 0;
  return {
    className: ` stack-card ${front ? "is-stack-front" : "is-stack-back"}`,
    attrs: ` data-stack-index="${stackIndex}" data-stack-kind="${kind}" data-stack-name="${escapeHtml(name)}" aria-hidden="${front ? "false" : "true"}" tabindex="${front ? "0" : "-1"}"`,
  };
}

function courseBlockMarkup(course, courseIndex, options = {}) {
  const periodCount = Math.max(course.endPeriod - course.startPeriod + 1, 1);
  const compact = periodCount <= 1;
  const stacked = Number.isInteger(options.stackIndex);
  const stackMeta = stackCardMeta(
    options.stackIndex,
    options.stackSize,
    "course",
    course.name,
  );
  const label = `${course.name}，${course.room || "地点待定"}，${formatCourseTime(course)}`;
  const past = options.past ?? false;
  return `<article class="course-block${compact ? " compact" : ""}${course.source === "custom" ? " custom-course" : ""}${past ? " is-past" : ""}${stackMeta.className}" data-course-order="${Math.min(courseIndex, 8)}" data-course-index="${courseIndex}" data-start-period="${course.startPeriod}" data-end-period="${course.endPeriod}" data-period-count="${periodCount}" role="button"${stackMeta.attrs || ' tabindex="0"'} aria-label="${escapeHtml(label)}">
    ${stacked ? `<span class="stack-kind-badge course-stack-kind">课程</span>` : ""}
    <strong>${escapeHtml(course.name)}</strong>
    <span class="course-room">${escapeHtml(course.room || "地点待定")}</span>
    ${course.source === "custom" ? `<span class="course-source-mark">自定义</span>` : ""}
  </article>`;
}

function examBlockMarkup(exam, range, examIndex, options = {}) {
  const countdown = examCountdown(exam, new Date());
  const periodCount = Math.max(range.endPeriod - range.startPeriod + 1, 1);
  const stackMeta = stackCardMeta(
    options.stackIndex,
    options.stackSize,
    "exam",
    exam.course,
  );
  const label = [
    exam.course,
    "考试",
    exam.time || "时间待定",
    exam.location || "地点待定",
  ].join("，");
  return `<article class="course-block exam-block${periodCount <= 1 ? " compact" : ""}${countdown.ended ? " is-past" : ""}${exam.source === "custom" ? " custom-exam" : ""}${stackMeta.className}" data-course-order="${Math.min(examIndex, 8)}" data-exam-id="${escapeHtml(exam.id)}" data-exam-date="${escapeHtml(exam.date || "")}" data-start-period="${range.startPeriod}" data-end-period="${range.endPeriod}" data-period-count="${periodCount}" data-end-at="${Number(exam.endAt) || 0}" role="button"${stackMeta.attrs || ' tabindex="0"'} aria-label="${escapeHtml(label)}">
    <span class="exam-block-label stack-kind-badge">考试</span>
    <strong>${escapeHtml(exam.course)}</strong>
    <span class="exam-block-time">${escapeHtml(exam.time || "时间待定")}</span>
  </article>`;
}

function setTimetableStackFront(stack, requestedIndex) {
  const cards = [...stack.querySelectorAll(":scope > .stack-card")];
  if (cards.length < 2) return;
  const count = cards.length;
  const frontIndex = ((Number(requestedIndex) % count) + count) % count;
  cards.forEach((card, index) => {
    const distance = (index - frontIndex + count) % count;
    const front = distance === 0;
    card.classList.toggle("is-stack-front", front);
    card.classList.toggle("is-stack-back", !front);
    card.style.setProperty("--stack-offset-y", `${Math.min(distance, 3) * 5}px`);
    card.style.setProperty(
      "--stack-scale",
      String(Math.max(1 - Math.min(distance, 3) * 0.035, 0.88)),
    );
    card.style.setProperty("--stack-z", String(12 - distance));
    card.dataset.stackDistance = String(distance);
    card.setAttribute("aria-hidden", front ? "false" : "true");
    card.tabIndex = front ? 0 : -1;
  });

  const frontCard = cards[frontIndex];
  const periodCount = Math.max(Number(frontCard.dataset.periodCount) || 1, 1);
  const stackStart = Number(stack.dataset.stackStartPeriod) || 1;
  const frontStart = Number(frontCard.dataset.startPeriod) || stackStart;
  stack.style.top = `${Math.max(0, frontStart - stackStart) * 54 + 2}px`;
  stack.style.setProperty("--stack-height", `${periodCount * 54 - 6}px`);
  stack.dataset.frontIndex = String(frontIndex);
  stack.dataset.frontKind = frontCard.dataset.stackKind || "";
  stack.setAttribute(
    "aria-label",
    `重叠安排，当前显示${frontCard.dataset.stackKind === "exam" ? "考试" : "课程"}：${frontCard.dataset.stackName || ""}`,
  );

  const next = cards[(frontIndex + 1) % count];
  const cycleButton = stack.querySelector('[data-stack-direction="cycle"]');
  const describe = (card) =>
    `${card.dataset.stackKind === "exam" ? "考试" : "课程"}“${card.dataset.stackName || ""}”`;
  if (cycleButton) {
    cycleButton.setAttribute("aria-label", `将${describe(next)}移到上层`);
    cycleButton.title = `切换到${describe(next)}`;
  }
}

function switchTimetableStack(stack) {
  const current = Number(stack?.dataset.frontIndex) || 0;
  setTimetableStackFront(stack, current + 1);
}

function loadWeekendMode() {
  try {
    const saved = localStorage.getItem(WEEKEND_STORAGE_KEY);
    if (saved === "auto" || saved === "show" || saved === "hide") return saved;
  } catch {}
  return "auto";
}

function saveWeekendMode(mode) {
  state.weekendMode = mode;
  try {
    localStorage.setItem(WEEKEND_STORAGE_KEY, mode);
  } catch {}
}

function weekHasWeekendActivity(weekCourses, days, examsByDate) {
  if ((weekCourses || []).some((course) => Number(course.weekday) >= 6)) {
    return true;
  }
  const sat = days[5];
  const sun = days[6];
  if (sat?.isToday || sun?.isToday) return true;
  if (sat && (examsByDate.get(sat.dateKey) || []).length > 0) return true;
  if (sun && (examsByDate.get(sun.dateKey) || []).length > 0) return true;
  return false;
}

function shouldCollapseWeekend(weekCourses, days, examsByDate) {
  if (state.weekendMode === "show") return false;
  if (state.weekendMode === "hide") return true;
  return !weekHasWeekendActivity(weekCourses, days, examsByDate);
}

function courseStartForDate(course, date) {
  const period = PERIOD_TIMES.find(
    (item) => item.period === Number(course?.startPeriod),
  );
  if (!period || !date) return null;
  const [hour, minute] = period.start.split(":").map(Number);
  return new Date(
    date.getFullYear(),
    date.getMonth(),
    date.getDate(),
    hour,
    minute,
    0,
    0,
  ).getTime();
}

function buildTodayFocusItems(now = new Date()) {
  const todayKey = localDateKey(now);
  const todayDate = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const nowMs = now.getTime();
  const items = [];

  for (const course of state.courses) {
    if (course.dateKey !== todayKey) continue;
    const startAt = courseStartForDate(course, todayDate);
    const endAt = courseEndForDate(course, todayDate);
    const startClock =
      PERIOD_TIMES.find((p) => p.period === Number(course.startPeriod))?.start || "";
    const status =
      endAt != null && nowMs >= endAt
        ? "past"
        : startAt != null && nowMs >= startAt
          ? "live"
          : "upcoming";
    items.push({
      kind: "course",
      course,
      title: course.name,
      time: startClock,
      room: course.room || "地点待定",
      startAt: startAt ?? Number.POSITIVE_INFINITY,
      status,
    });
  }

  for (const exam of state.exams) {
    if (exam.date !== todayKey) continue;
    const countdown = examCountdown(exam, now);
    const startAt = Number.isFinite(exam.startAt)
      ? Number(exam.startAt)
      : Number.POSITIVE_INFINITY;
    const status = countdown.ended
      ? "past"
      : Number.isFinite(exam.startAt) && nowMs >= Number(exam.startAt)
        ? "live"
        : "upcoming";
    items.push({
      kind: "exam",
      exam,
      title: `${exam.course}（考试）`,
      time: (exam.time || "").split("-")[0] || "今日",
      room: exam.location || "考场待定",
      startAt,
      status,
    });
  }

  for (const task of state.tasks || []) {
    if (task.done || task.dueDate !== todayKey) continue;
    items.push({
      kind: "task",
      task,
      title: `${task.title}（DDL）`,
      time: task.dueTime || "23:59",
      room: task.course || "今日截止",
      startAt: Number.isFinite(task.dueAt) ? Number(task.dueAt) : Number.POSITIVE_INFINITY,
      status: Number.isFinite(task.dueAt) && nowMs >= Number(task.dueAt) ? "past" : "upcoming",
    });
  }

  return items.sort((a, b) => a.startAt - b.startAt);
}

function nextTomorrowPeek(now = new Date()) {
  const tomorrow = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
  const tomorrowKey = localDateKey(tomorrow);
  const tomorrowCourses = state.courses
    .filter((course) => course.dateKey === tomorrowKey)
    .sort((a, b) => Number(a.startPeriod) - Number(b.startPeriod));
  if (tomorrowCourses.length) {
    const first = tomorrowCourses[0];
    const startClock =
      PERIOD_TIMES.find((p) => p.period === Number(first.startPeriod))?.start || "";
    const prefix = tomorrowCourses.length > 1 ? `明天共 ${tomorrowCourses.length} 节 · 首节` : "明天";
    return `${prefix} ${startClock} ${first.name}${first.room ? ` · ${first.room}` : ""}`;
  }
  const tomorrowExams = state.exams.filter((exam) => exam.date === tomorrowKey);
  if (tomorrowExams.length) {
    const first = tomorrowExams[0];
    return `明天考试 ${first.time || ""} ${first.course}`.trim();
  }
  return "明天也暂无安排，好好休息";
}

function renderTodayBanner(hasData) {
  if (!hasData) {
    state.todayItems = [];
    elements.todayBanner.classList.add("hidden");
    elements.todayBanner.innerHTML = "";
    return;
  }

  const now = new Date();
  const items = buildTodayFocusItems(now);
  state.todayItems = items;
  elements.todayBanner.classList.remove("hidden");

  if (!items.length) {
    const tomorrow = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1);
    const tomorrowKey = localDateKey(tomorrow);
    const tomorrowCourses = state.courses
      .filter((course) => course.dateKey === tomorrowKey)
      .sort((a, b) => Number(a.startPeriod) - Number(b.startPeriod));
    if (tomorrowCourses.length) {
      const tomorrowChips = tomorrowCourses
        .map((course) => {
          const startClock =
            PERIOD_TIMES.find((p) => p.period === Number(course.startPeriod))?.start || "";
          return `<span class="today-focus-chip" role="listitem"><small>${escapeHtml(startClock)}</small><strong>${escapeHtml(course.name)}</strong></span>`;
        })
        .join("");
      const stripClass = tomorrowCourses.length > 2 ? "today-focus-strip is-scrollable" : "today-focus-strip";
      elements.todayBanner.innerHTML = `
        <div class="${stripClass}" role="list">
          <span class="today-focus-badge is-done">今日无课</span>
          <span class="today-focus-chip is-tomorrow-tag"><small>明日</small></span>
          ${tomorrowChips}
        </div>
      `;
    } else {
      elements.todayBanner.innerHTML = `
        <div class="today-focus-head">
          <div class="today-focus-lead">
            <span class="today-focus-badge is-done">今日无课</span>
            <span class="today-focus-summary">${escapeHtml(nextTomorrowPeek(now))}</span>
          </div>
        </div>
      `;
    }
    bindTodayStripFade();
    return;
  }

  const liveItem = items.find((item) => item.status === "live");
  const nextItem = items.find((item) => item.status === "upcoming");
  const remainingCount = items.filter((item) => item.status !== "past").length;
  const focus = liveItem || nextItem;

  let badgeClass = "today-focus-badge";
  let badgeText = "今日安排";
  let summaryText = "";
  let countText = "";

  if (liveItem) {
    badgeClass += liveItem.kind === "exam" ? " is-exam" : " is-live";
    badgeText = liveItem.kind === "exam" ? "考试中" : "上课中";
    summaryText = `${liveItem.title} · ${liveItem.room}`;
    countText = remainingCount > 1 ? `剩余 ${remainingCount} 项` : "当前进行";
  } else if (nextItem) {
    if (nextItem.kind === "exam") badgeClass += " is-exam";
    badgeText = nextItem.time ? `下节 ${nextItem.time}` : "待进行";
    summaryText = `${nextItem.title} · ${nextItem.room}`;
    countText = `今日剩 ${remainingCount} / ${items.length}`;
  } else {
    badgeClass += " is-done";
    badgeText = "今日已完成";
    summaryText = `今天 ${items.length} 项安排已全部结束`;
    const peek = nextTomorrowPeek(now);
    countText =
      peek.startsWith("明天 ") || peek.startsWith("明天共 ")
        ? "明天有课"
        : peek.startsWith("明天考试")
          ? "明天有考"
          : "";
  }

  const chips = items
    .map((item, idx) => {
      const classes = [
        "today-focus-chip",
        item.status === "live" ? "is-live" : "",
        item.status === "past" ? "is-past" : "",
        item.kind === "exam" ? "is-exam" : "",
        item.kind === "task" ? "is-task" : "",
      ]
        .filter(Boolean)
        .join(" ");
      return `<button class="${classes}" type="button" data-today-index="${idx}">
        <small>${escapeHtml(item.time || "—")}</small>
        <strong>${escapeHtml(item.title)}</strong>
        <small>${escapeHtml(item.room)}</small>
      </button>`;
    })
    .join("");

  const stripClass = items.length > 3 ? "today-focus-strip is-scrollable" : "today-focus-strip";
  elements.todayBanner.innerHTML = `
    <div class="today-focus-head">
      <div class="today-focus-lead">
        <span class="${badgeClass}">${escapeHtml(badgeText)}</span>
        <span class="today-focus-summary">${escapeHtml(summaryText)}</span>
      </div>
      ${countText ? `<span class="today-focus-count">${escapeHtml(countText)}</span>` : ""}
    </div>
    <div class="${stripClass}" role="list">${chips}</div>
  `;
  bindTodayStripFade();
}

function bindTodayStripFade() {
  const strip = elements.todayBanner?.querySelector(".today-focus-strip.is-scrollable");
  if (!strip) return;
  const syncFade = () => {
    const sl = strip.scrollLeft;
    const max = strip.scrollWidth - strip.clientWidth;
    strip.classList.toggle("is-scrolled", sl > 4 && sl < max - 4);
    strip.classList.toggle("at-end", sl >= max - 4 && max > 4);
  };
  strip.addEventListener("scroll", syncFade, { passive: true });
  requestAnimationFrame(syncFade);
}

function renderTimetableGrid(weekCourses, days, examsByDate = new Map(), { collapseWeekend = false } = {}) {
  const visibleDays = collapseWeekend ? days.slice(0, 5) : days;
  elements.timetableGrid.classList.toggle("is-weekdays-only", collapseWeekend);
  let rows = `<div class="time-rail">`;
  for (const { period, start, end } of PERIOD_TIMES) {
    rows += `<div class="time-cell"><strong>${period}</strong><span>${start}</span><span>${end}</span></div>`;
  }
  rows += `</div>`;
  let dayColumns = `<div class="day-columns">`;
  for (const [index, dayInfo] of visibleDays.entries()) {
    const weekday = index + 1;
    const dayCourses = (weekCourses || []).filter(
      (course) => course.weekday === weekday,
    );
    const dayExamEntries = examGridEntries(examsByDate.get(dayInfo.dateKey) || []);
    const dayItems = [
      ...dayExamEntries.map((entry) => ({
        kind: "exam",
        startPeriod: entry.range.startPeriod,
        endPeriod: entry.range.endPeriod,
        entry,
      })),
      ...dayCourses.map((course) => ({
        kind: "course",
        startPeriod: Number(course.startPeriod),
        endPeriod: Number(course.endPeriod),
        course,
      })),
    ].sort(
      (left, right) =>
        left.startPeriod - right.startPeriod ||
        (left.kind === right.kind ? 0 : left.kind === "exam" ? -1 : 1) ||
        left.endPeriod - right.endPeriod,
    );
    const groupsByStart = new Map();
    let currentGroup = null;
    for (const item of dayItems) {
      if (!currentGroup || item.startPeriod > currentGroup.maxEnd) {
        currentGroup = {
          minStart: item.startPeriod,
          maxEnd: item.endPeriod,
          exams: [],
          courses: [],
        };
        groupsByStart.set(item.startPeriod, currentGroup);
      } else {
        currentGroup.maxEnd = Math.max(currentGroup.maxEnd, item.endPeriod);
      }
      if (item.kind === "exam") currentGroup.exams.push(item.entry);
      else currentGroup.courses.push(item.course);
    }
    dayColumns += `<div class="day-column${dayInfo.isToday ? " is-today" : ""}" data-date-key="${dayInfo.dateKey}">`;
    for (const { period } of PERIOD_TIMES) {
      const coveringCourses = dayCourses.filter(
        (item) => item.startPeriod <= period && item.endPeriod >= period,
      );
      const group = groupsByStart.get(period) || null;
      const startingExams = group ? group.exams : [];
      const startingCourses = group ? group.courses : [];
      const hasCourse = coveringCourses.length > 0;
      const startsHere = dayCourses.some((item) => item.startPeriod === period);
      const hasExamHere = dayExamEntries.some(({ range }) => range.startPeriod === period);
      const covered = hasCourse && !startsHere;
      const stackSize = startingExams.length + startingCourses.length;
      dayColumns += `<div class="grid-cell${hasCourse ? " has-course" : ""}${startsHere ? " course-start" : ""}${covered ? " covered" : ""}${hasExamHere ? " has-exam" : ""}" data-day="${dayInfo.day}" data-period="${period}">`;
      if (stackSize >= 2) {
        const firstIsExam = startingExams.length > 0;
        const firstLabel = firstIsExam
          ? `考试：${startingExams[0].exam.course}`
          : `课程：${startingCourses[0].name}`;
        const stackName = [
          ...startingExams.map(({ exam }) => `考试 ${exam.course}`),
          ...startingCourses.map((item) => `课程 ${item.name}`),
        ].join("、");
        dayColumns += `<div class="block-stack" data-stack-key="${dayInfo.dateKey}-${period}" data-stack-start-period="${period}" data-stack-size="${stackSize}" data-front-index="0" data-front-kind="${firstIsExam ? "exam" : "course"}" role="group" aria-label="${escapeHtml(`重叠安排，当前显示${firstLabel}`)}" title="${escapeHtml(stackName)}">`;
        startingExams.forEach((entry, stackIndex) => {
          dayColumns += examBlockMarkup(entry.exam, entry.range, entry.index, {
            stackIndex,
            stackSize,
          });
        });
        startingCourses.forEach((courseItem, offset) => {
          const courseIndex = (weekCourses || []).indexOf(courseItem);
          dayColumns += courseBlockMarkup(courseItem, courseIndex, {
            stackIndex: startingExams.length + offset,
            stackSize,
            past: isCoursePast(courseItem, dayInfo.date),
          });
        });
        dayColumns += `<div class="stack-controls" role="group" aria-label="切换重叠安排">
          <button data-stack-direction="cycle" type="button" aria-label="切换重叠卡片">↻</button>
        </div></div>`;
      } else if (startingCourses.length === 1) {
        const courseItem = startingCourses[0];
        const courseIndex = (weekCourses || []).indexOf(courseItem);
        dayColumns += courseBlockMarkup(courseItem, courseIndex, {
          past: isCoursePast(courseItem, dayInfo.date),
        });
      } else if (startingExams.length === 1) {
        const entry = startingExams[0];
        dayColumns += examBlockMarkup(entry.exam, entry.range, entry.index);
      }
      dayColumns += `</div>`;
    }
    dayColumns += `</div>`;
  }
  dayColumns += `</div>`;
  const tasksByDate = new Map();
  for (const task of state.tasks || []) {
    if (task.done || !task.dueDate) continue;
    if (!tasksByDate.has(task.dueDate)) tasksByDate.set(task.dueDate, []);
    tasksByDate.get(task.dueDate).push(task);
  }
  elements.timetableGrid.innerHTML = `
    <div class="timetable-head">
      <div class="time-label">节次</div>
      <div class="day-heads">${renderDayHeads(visibleDays, examsByDate, tasksByDate)}</div>
    </div>
    <div class="timetable-body">${rows}${dayColumns}</div>
  `;
  for (const block of elements.timetableGrid.querySelectorAll("[data-course-order]")) {
    block.style.setProperty("--course-order", block.dataset.courseOrder);
  }
  for (const stack of elements.timetableGrid.querySelectorAll(".block-stack")) {
    setTimetableStackFront(stack, 0);
  }
}

function renderEmptyGrid(days = weekDayMetadata(state.selectedWeek || 1), examsByDate = new Map(), options = {}) {
  renderTimetableGrid([], days, examsByDate, options);
}

function showCourseDialog(course) {
  if (!course) return;
  const weekdayLabels = ["", "周一", "周二", "周三", "周四", "周五", "周六", "周日"];
  const monday = mondayForWeek(course.week);
  const courseDate = monday
    ? new Date(
        monday.getFullYear(),
        monday.getMonth(),
        monday.getDate() + course.weekday - 1,
      )
    : null;
  const start = PERIOD_TIMES.find((item) => item.period === course.startPeriod);
  const end = PERIOD_TIMES.find((item) => item.period === course.endPeriod);

  elements.courseDay.textContent = [
    `第 ${course.week} 周`,
    weekdayLabels[course.weekday] || "",
    course.dateKey ? course.dateKey : courseDate ? formatDate(courseDate) : "",
    course.source === "custom"
      ? course.recurring
        ? "自定义 · 每周重复"
        : "自定义 · 单次"
      : "",
  ]
    .filter(Boolean)
    .join(" · ");
  elements.courseTitle.textContent = course.name || "未命名课程";
  elements.courseRoom.textContent = course.room || "地点待定";
  elements.courseTime.textContent = [
    formatCourseTime(course),
    start && end ? `${start.start} - ${end.end}` : "",
  ]
    .filter(Boolean)
    .join(" · ");
  elements.courseTeacher.textContent = course.teacher || "未填写";
  elements.courseClasses.textContent = course.classes || "未填写";
  elements.courseContent.textContent = course.content || "";
  elements.courseContentRow.classList.toggle("hidden", !course.content);
  state.activeCourseOccurrence = course;
  const todayKey = localDateKey(new Date());
  const occurrenceDate =
    course.dateKey ||
    (courseDate ? localDateKey(courseDate) : "");
  const canDelete = Boolean(occurrenceDate && occurrenceDate >= todayKey);
  elements.deleteCourseOccurrence.classList.toggle("hidden", !canDelete);
  elements.deleteCourseOccurrence.textContent =
    course.source === "custom" ? "删除本次自定义课程" : "删除本次学校课程";
  openDialog(elements.courseDialog);
}

function render() {
  const courseWeeks = [
    ...new Set(state.courses.map((course) => course.week).filter(Boolean)),
  ].sort((a, b) => a - b);
  const availableWeeks = [
    ...new Set([...courseWeeks, ...examWeekNumbers(state.exams)]),
  ].sort((a, b) => a - b);
  const hasCourseData = courseWeeks.length > 0;
  const hasData = availableWeeks.length > 0;
  state.availableWeeks = availableWeeks;

  if (!state.selectedWeek || (hasData && !availableWeeks.includes(state.selectedWeek))) {
    const candidate =
      (hasCourseData &&
        detectCurrentWeek(state.courses, new Date(), state.anchor)) ||
      weekContainingDateKey(localDateKey(new Date())) ||
      availableWeeks[0] ||
      9;
    state.selectedWeek =
      hasData && !availableWeeks.includes(candidate)
        ? availableWeeks.reduce((nearest, week) =>
            Math.abs(week - candidate) < Math.abs(nearest - candidate) ? week : nearest,
          )
        : candidate;
  }

  const weekCourses = hasCourseData
    ? coursesForWeek(state.courses, state.selectedWeek)
    : [];
  const days = weekDayMetadata(state.selectedWeek);
  const weekExams = examsForDays(state.exams, days);
  const examsByDate = new Map();
  for (const exam of weekExams) {
    if (!examsByDate.has(exam.date)) examsByDate.set(exam.date, []);
    examsByDate.get(exam.date).push(exam);
  }
  state.currentWeekCourses = weekCourses;
  const monday = mondayForDisplayWeek(state.selectedWeek);
  elements.weekHeading.textContent = `第 ${state.selectedWeek} 周`;
  elements.weekRange.textContent = `${formatDate(monday)} - ${formatDate(new Date(monday.getFullYear(), monday.getMonth(), monday.getDate() + 6))}`;
  elements.recordCount.textContent = hasData
    ? [
        hasCourseData ? `${state.courses.length} 条课程` : "",
        state.exams.length ? `${state.exams.length} 场考试` : "",
      ]
        .filter(Boolean)
        .join(" · ")
    : "尚未同步";
  const hasWeekend = weekHasWeekendActivity(weekCourses, days, examsByDate);
  const collapseWeekend = hasData && shouldCollapseWeekend(weekCourses, days, examsByDate);
  if (elements.timetableModeHint) {
    elements.timetableModeHint.textContent = collapseWeekend
      ? "工作日 5 天视图（周末已折叠）"
      : "7 天同屏显示";
  }
  if (elements.weekendToggle) {
    elements.weekendToggle.classList.toggle("hidden", !hasData);
    elements.weekendToggle.classList.toggle("is-collapsed", collapseWeekend);
    elements.weekendToggle.textContent = collapseWeekend
      ? "显示周末"
      : hasWeekend && state.weekendMode === "auto"
        ? "收起周末"
        : "仅看工作日";
  }
  renderTodayBanner(hasData);

  if (!hasData) {
    elements.scheduleState.textContent =
      "课表尚未同步。你可以前往“我的”登录学校教务，或进入“自定义课表”先添加本地课程。";
    elements.scheduleState.classList.remove("hidden");
    renderEmptyGrid(days, examsByDate, { collapseWeekend: false });
  } else {
    const realCurrentWeek =
      academicWeekForDate(new Date(), state.anchor) ?? state.anchor?.week;
    const weekPrefix =
      state.selectedWeek === realCurrentWeek
        ? "当前周"
        : `第 ${state.selectedWeek} 周`;
    elements.scheduleState.textContent = [
      weekPrefix,
      weekCourses.length ? `${weekCourses.length} 门课程` : "",
      weekExams.length ? `${weekExams.length} 场考试` : "",
    ]
      .filter(Boolean)
      .join(" · ");
    elements.scheduleState.classList.remove("hidden");
    renderTimetableGrid(weekCourses, days, examsByDate, { collapseWeekend });
  }

  if (hasData) {
    elements.focusWeekStrip.innerHTML = availableWeeks
      .map(
        (week) =>
          `<button class="week-chip${week === state.selectedWeek ? " active" : ""}" data-week="${week}" type="button">${week}周</button>`,
      )
      .join("");
    const activeChip = elements.focusWeekStrip.querySelector(
      `[data-week="${state.selectedWeek}"]`,
    );
    if (activeChip) {
      const strip = elements.focusWeekStrip;
      strip.scrollLeft = activeChip.offsetLeft - strip.clientWidth / 2 + activeChip.clientWidth / 2;
    }
  } else {
    elements.focusWeekStrip.innerHTML = "";
  }

  renderBackgroundPreview();
  renderAccount();
  finishLoading();
}


function clearStaleSemesterExams() {
  loadExamState();
  state.officialExams = [];
  state.exams = mergeExamLists([], state.customExams);
  state.examFetchedAt = null;
  state.examHasSynced = false;
  state.examError = "";
  state.expandedExamIds.clear();
  saveExamState();
  renderExams();
  updateScheduleSubTabBadges();
}

function consumeApiPayload(payload, { preserveView = false } = {}) {
  const [records, calendarRows, anchorMetadata] = payload;
  const courses = normalizeCourses(records || []);
  const semesterChanged = Boolean(state.semester && state.semester !== SEMESTER);
  if (!courses.length) {
    if (semesterChanged) {
      state.semester = SEMESTER;
      state.schoolCourses = [];
      state.hiddenSchoolCourses = [];
      state.anchor = null;
      state.selectedWeek = null;
      state.fetchedAt = Date.now();
      state.authenticated = true;
      state.hasSynced = state.customCourseRules.length > 0;
      state.error = "";
      state.pendingRestoreHidden = [];
      clearStaleSemesterExams();
      saveState();
      render();
      if (!preserveView) setView("schedule");
      toast("新学期暂无排课，已清空旧学期课表");
      return;
    }
    throw new Error("接口没有返回任何课程。");
  }

  const anchoredWeek =
    Number(anchorMetadata?.week ?? anchorMetadata?.zc ?? anchorMetadata) || null;
  const calendarWeek =
    Number((calendarRows || []).find((row) => Number(row?.zc))?.zc) || null;
  const monday = getWeekAnchor(calendarRows || []);
  const inferredWeek =
    anchoredWeek ||
    calendarWeek ||
    (monday
      ? detectCurrentWeek(courses, monday, {
          week: 1,
          monday: SEMESTER_START_MONDAY,
        })
      : null);
  if (semesterChanged) {
    state.hiddenSchoolCourses = [];
    clearStaleSemesterExams();
  }
  state.semester = SEMESTER;
  state.schoolCourses = courses;
  state.anchor = monday && inferredWeek ? { week: inferredWeek, monday } : null;
  ensureCourseAnchor();
  refreshCourseOccurrences();
  const hiddenReconcile = reconcileHiddenSchoolCourses();
  state.selectedWeek = null;
  state.fetchedAt = Date.now();
  state.authenticated = true;
  state.hasSynced = true;
  state.error = "";
  saveState();
  render();
  if (!preserveView) setView("schedule");
  if (hiddenReconcile.present.length) {
    setTimeout(() => openRestoreSchoolDialog(hiddenReconcile.present), 80);
  } else {
    state.pendingRestoreHidden = [];
  }
  if (hiddenReconcile.removed > 0) {
    toast(`已清理 ${hiddenReconcile.removed} 条学校已不存在的隐藏记录`);
  }
}

function consumeApiText(text, options) {
  return consumeApiPayload(parseApiResponse(text), options);
}

function consumeBridgeResponse(text, options) {
  const envelope = JSON.parse(text);
  const merged = mergeSemesterWithWeek(envelope.full, envelope.calendar);
  const week = Number(envelope.week) || merged.week || fallbackCourseAnchor().week;
  return consumeApiPayload([merged.records, merged.calendarRows, week], options);
}

function requestTimetableViaBridge() {
  const api = window.GDUTSchedule;
  if (!api?.fetchTimetable) return null;
  const requestId = `schedule-${Date.now()}`;

  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => {
      window.removeEventListener("gdut-timetable", listener);
      reject(new Error("读取课表超时，请重新登录。"));
    }, 35_000);

    const listener = (event) => {
      const detail = event.detail;
      if (detail?.requestId !== requestId) return;
      clearTimeout(timeout);
      window.removeEventListener("gdut-timetable", listener);
      if (detail.success) resolve(detail.text);
      else reject(new Error(detail.message || "课表读取失败。"));
    };

    window.addEventListener("gdut-timetable", listener);
    try {
      api.fetchTimetable(SEMESTER, requestId);
    } catch (error) {
      clearTimeout(timeout);
      window.removeEventListener("gdut-timetable", listener);
      reject(error);
    }
  });
}

function requestExamsViaBridge() {
  const api = window.GDUTSchedule;
  if (!api?.fetchExams) return null;
  const requestId = `exams-${Date.now()}`;

  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => {
      window.removeEventListener("gdut-exams", listener);
      reject(new Error("读取考试安排超时，请重新登录。"));
    }, 35_000);

    const listener = (event) => {
      const detail = event.detail;
      if (detail?.requestId !== requestId) return;
      clearTimeout(timeout);
      window.removeEventListener("gdut-exams", listener);
      if (detail.success) resolve(detail.text);
      else reject(new Error(detail.message || "考试安排读取失败。"));
    };

    window.addEventListener("gdut-exams", listener);
    try {
      api.fetchExams(SEMESTER, requestId);
    } catch (error) {
      clearTimeout(timeout);
      window.removeEventListener("gdut-exams", listener);
      reject(error);
    }
  });
}

function consumeExamText(text) {
  state.officialExams = parseExamResponse(text, new Date());
  state.exams = mergeExamLists(
    state.officialExams,
    state.customExams,
    new Date(),
  );
  state.examFetchedAt = Date.now();
  state.examAuthenticated = true;
  state.examHasSynced = true;
  state.examError = "";
  state.authenticated = true;
  saveExamState();
  syncFocusSchedule();
  renderAccount();
  render();
  renderExams();
}

async function fetchExamsFromWebView() {
  const epoch = state.dataEpoch;
  const bridgeResult = requestExamsViaBridge();
  if (!bridgeResult) {
    throw new Error("当前环境没有学校登录会话，请使用 Android 安装包。");
  }
  const text = await bridgeResult;
  if (epoch !== state.dataEpoch) return;
  consumeExamText(text);
}

async function syncExams({ silent = false } = {}) {
  if (state.examSyncing) return;
  state.examSyncing = true;
  state.examError = "";
  renderExams();
  try {
    await fetchExamsFromWebView();
    if (!silent) toast("考试安排已更新");
  } catch (error) {
    state.examError = error.message || String(error);
    if (/登录|认证|会话/.test(state.examError)) {
      state.examAuthenticated = false;
    }
    if (!silent) toast(state.examError);
  } finally {
    state.examSyncing = false;
    renderExams();
  }
}

function requestGradesViaBridge() {
  const api = window.GDUTSchedule;
  if (!api?.fetchGrades) return null;
  const requestId = `grades-${Date.now()}`;

  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => {
      window.removeEventListener("gdut-grades", listener);
      reject(new Error("读取全学期成绩超时，请重新登录。"));
    }, 90_000);

    const listener = (event) => {
      const detail = event.detail;
      if (detail?.requestId !== requestId) return;
      clearTimeout(timeout);
      window.removeEventListener("gdut-grades", listener);
      if (detail.success) resolve(detail.text);
      else reject(new Error(detail.message || "成绩读取失败。"));
    };

    window.addEventListener("gdut-grades", listener);
    try {
      api.fetchGrades(requestId);
    } catch (error) {
      clearTimeout(timeout);
      window.removeEventListener("gdut-grades", listener);
      reject(error);
    }
  });
}

function consumeGradeText(text) {
  const result = parseGradeResponse(text);
  state.grades = normalizeGrades(result.grades);
  state.gradeFetchedAt = Date.now();
  state.gradeAuthenticated = true;
  state.gradeHasSynced = true;
  state.gradeError = "";
  state.authenticated = true;
  saveGradeState();
  renderAccount();
  renderGrades();
}

async function fetchGradesFromWebView() {
  const epoch = state.dataEpoch;
  const bridgeResult = requestGradesViaBridge();
  if (!bridgeResult) {
    throw new Error("当前环境没有学校登录会话，请使用 Android 安装包。");
  }
  const text = await bridgeResult;
  if (epoch !== state.dataEpoch) return;
  consumeGradeText(text);
}

async function syncGrades({ silent = false } = {}) {
  if (state.gradeSyncing) return;
  state.gradeSyncing = true;
  state.gradeError = "";
  renderGrades();
  try {
    await fetchGradesFromWebView();
    if (!silent) toast("成绩已更新");
  } catch (error) {
    state.gradeError = error.message || String(error);
    if (/登录|认证|会话/.test(state.gradeError)) {
      state.gradeAuthenticated = false;
    }
    if (!silent) toast(state.gradeError);
  } finally {
    state.gradeSyncing = false;
    renderGrades();
  }
}

async function fetchFromWebView(options = {}) {
  const epoch = state.dataEpoch;
  const bridgeResult = requestTimetableViaBridge();
  if (bridgeResult) {
    const text = await bridgeResult;
    if (epoch !== state.dataEpoch) return;
    consumeBridgeResponse(text, options);
    return;
  }

  if (location.protocol === "https:" && !location.pathname.endsWith("/public/index.html")) {
    const response = await fetch(
      `${BASE_URL}/xsgrkbcx!getKbRq.action?xnxqdm=${SEMESTER}`,
      { credentials: "include", cache: "no-store" },
    );
    if (!response.ok) throw new Error(`教务系统返回 HTTP ${response.status}`);
    const text = await response.text();
    if (epoch !== state.dataEpoch) return;
    consumeApiText(text, options);
    return;
  }

  throw new Error("当前预览环境没有登录会话。请先使用 Android 安装包连接学校。");
}

async function login() {
  if (state.loginPending) return;
  const destination = state.view;
  if (window.GDUTSchedule?.openLogin) {
    state.loginPending = true;
    try {
      showLoading("请在学校统一认证页完成登录…");
      await new Promise((resolve, reject) => {
        const cleanup = () => {
          window.removeEventListener("gdut-login-success", listener);
          window.removeEventListener("gdut-login-cancel", cancelListener);
          window.removeEventListener("gdut-login-error", errorListener);
        };

        const timeout = setTimeout(() => {
          cleanup();
          reject(new Error("登录等待超时。请检查网络后重试。"));
        }, 5 * 60 * 1000);

        const listener = () => {
          clearTimeout(timeout);
          cleanup();
          resolve();
        };

        const cancelListener = () => {
          clearTimeout(timeout);
          cleanup();
          reject(new Error("已取消学校登录。"));
        };

        const errorListener = (event) => {
          clearTimeout(timeout);
          cleanup();
          reject(new Error(event.detail?.message || "登录页打开失败。"));
        };

        window.addEventListener("gdut-login-success", listener);
        window.addEventListener("gdut-login-cancel", cancelListener);
        window.addEventListener("gdut-login-error", errorListener);
        try {
          window.GDUTSchedule.openLogin();
        } catch (error) {
          clearTimeout(timeout);
          cleanup();
          reject(error);
        }
      });
      showLoading("登录成功，正在读取课表…");
      loadExamState();
      loadGradeState();
      const hadPreviousExamSync = Boolean(
        state.examHasSynced || state.officialExams.length > 0,
      );
      const hadPreviousGradeSync = Boolean(
        state.gradeHasSynced || state.grades.length > 0,
      );
      const prevExamKeys = new Set(state.officialExams.map(examDiffKey));
      const prevGradeKeys = new Set(state.grades.map(gradeDiffKey));
      const loginEpoch = state.dataEpoch;
      // Campus APIs are independent after authentication. Start them together
      // so the schedule no longer waits for exams or grades to finish first.
      state.syncing = true;
      const schedulePromise = fetchFromWebView();
      const examPromise = syncExams({ silent: true });
      const gradePromise = syncGrades({ silent: true });
      try {
        await schedulePromise;
      } finally {
        state.syncing = false;
        finishLoading();
      }
      if (destination === "exams") setView("exams");
      if (destination === "grades") setView("grades");
      maybePromptFirstSyncPermissionGuide();
      Promise.allSettled([examPromise, gradePromise]).then(() => {
        if (loginEpoch !== state.dataEpoch) return;
        const addedExams = hadPreviousExamSync
          ? state.officialExams.filter((exam) => !prevExamKeys.has(examDiffKey(exam)))
          : [];
        const addedGrades = hadPreviousGradeSync
          ? state.grades.filter((grade) => !prevGradeKeys.has(gradeDiffKey(grade)))
          : [];
        if (addedExams.length > 0 || addedGrades.length > 0) {
          openSyncUpdateDialog({ exams: addedExams, grades: addedGrades });
        }
      });
      return;
    } finally {
      state.loginPending = false;
    }
  }

  showError("浏览器预览无法直接登录学校。请先在 Android 手机安装 App；或者复制课表接口 JSON，使用“从剪贴板导入”。");
  setView("mine");
}

function examDiffKey(exam) {
  return [
    String(exam?.course || "").trim(),
    String(exam?.date || "").trim(),
    String(exam?.time || "").trim(),
  ].join("|");
}

function gradeDiffKey(grade) {
  return [
    String(grade?.termCode || grade?.termName || "").trim(),
    String(grade?.course || "").trim(),
    String(grade?.score || "").trim(),
  ].join("|");
}

function openSyncUpdateDialog({ exams = [], grades = [] } = {}) {
  const hasExams = exams.length > 0;
  const hasGrades = grades.length > 0;
  if (!hasExams && !hasGrades) return;

  elements.syncUpdateTitle.textContent =
    hasExams && hasGrades
      ? "读取到新的考试安排与成绩"
      : hasExams
        ? "读取到新的考试安排"
        : "读取到新的课程成绩";

  elements.syncUpdatePills.innerHTML = [
    hasExams
      ? `<span class="sync-update-pill is-exam">新增 ${exams.length} 场考试</span>`
      : "",
    hasGrades
      ? `<span class="sync-update-pill is-grade">新增 ${grades.length} 门成绩</span>`
      : "",
  ].join("");

  const sections = [];
  if (hasExams) {
    const visible = exams.slice(0, 4);
    const items = visible
      .map((exam) => {
        const meta = [exam.date, exam.time, exam.location].filter(Boolean).join(" · ");
        const badge = examCountdown(exam, new Date()).label || exam.date || "新安排";
        return `<div class="sync-update-item">
          <div class="sync-update-item-main">
            <div class="sync-update-item-name">${escapeHtml(exam.course || "未命名考试")}</div>
            <div class="sync-update-item-meta">${escapeHtml(meta || "时间地点待定")}</div>
          </div>
          <span class="sync-update-badge">${escapeHtml(badge)}</span>
        </div>`;
      })
      .join("");
    const more =
      exams.length > visible.length
        ? `<p class="sync-update-more">其余 ${exams.length - visible.length} 场请前往考试列表查看</p>`
        : "";
    sections.push(
      `<div><p class="sync-update-group-title">新增考试安排</p><div class="sync-update-list">${items}</div>${more}</div>`,
    );
  }

  if (hasGrades) {
    const visible = grades.slice(0, 4);
    const items = visible
      .map((grade) => {
        const creditText = Number.isFinite(grade.credit) ? `${grade.credit} 学分` : "";
        const gpaText = Number.isFinite(grade.gpa) ? `绩点 ${grade.gpa}` : "";
        const meta = [creditText, gpaText, grade.termName].filter(Boolean).join(" · ");
        return `<div class="sync-update-item">
          <div class="sync-update-item-main">
            <div class="sync-update-item-name">${escapeHtml(grade.course || "未命名课程")}</div>
            <div class="sync-update-item-meta">${escapeHtml(meta || "已出成绩")}</div>
          </div>
          <span class="sync-update-badge">${escapeHtml(grade.score || "已出")}</span>
        </div>`;
      })
      .join("");
    const more =
      grades.length > visible.length
        ? `<p class="sync-update-more">其余 ${grades.length - visible.length} 门请前往成绩列表查看</p>`
        : "";
    sections.push(
      `<div><p class="sync-update-group-title">新增课程成绩</p><div class="sync-update-list">${items}</div>${more}</div>`,
    );
  }

  elements.syncUpdateBody.innerHTML = sections.join("");
  elements.syncUpdateGoExams.classList.toggle("hidden", !hasExams);
  elements.syncUpdateGoGrades.classList.toggle("hidden", !hasGrades);
  const stacked = [
    ...document.querySelectorAll(".dialog-backdrop:not(.hidden)"),
  ].some((dialog) => dialog !== elements.syncUpdateDialog);
  elements.syncUpdateDialog.classList.toggle("is-stacked", stacked);
  openDialog(elements.syncUpdateDialog);
}

async function sync() {
  if (state.syncing) return;
  state.syncing = true;
  try {
    showLoading("正在同步学校课表…");
    await fetchFromWebView();
    toast("课表已更新");
  } catch (error) {
    const message = error.message || String(error);
    if (state.courses.length > 0) {
      state.error = message;
      renderAccount();
      toast(message);
    } else {
      showError(message, "同步失败");
      setView("mine");
    }
  } finally {
    state.syncing = false;
    finishLoading();
  }
}

async function refreshCurrentView() {
  if (state.view === "exams") {
    await syncExams();
    return;
  }
  if (state.view === "grades") {
    await syncGrades();
    return;
  }
  await sync();
}

function changeWeek(delta) {
  const weeks = state.availableWeeks.length
    ? state.availableWeeks
    : [...new Set(state.courses.map((course) => course.week).filter(Boolean))].sort(
        (a, b) => a - b,
      );
  if (!weeks.length) return;
  const currentIndex = weeks.indexOf(state.selectedWeek);
  const baseIndex =
    currentIndex >= 0
      ? currentIndex
      : weeks.reduce(
          (best, week, idx) =>
            Math.abs(week - Number(state.selectedWeek || 1)) <
            Math.abs(weeks[best] - Number(state.selectedWeek || 1))
              ? idx
              : best,
          0,
        );
  const next = weeks[Math.min(Math.max(baseIndex + delta, 0), weeks.length - 1)];
  if (next && next !== state.selectedWeek) {
    elements.scheduleView.classList.remove("md-nav-forward", "md-nav-backward");
    state.selectedWeek = next;
    render();
    playWeekSlide(delta);
    updateFocusWeekChip();
    persistSelection();
  }
}

let weekSwipe = null;

function playWeekSlide(direction) {
  void direction;
}

function startWeekSwipe(event) {
  if (event.pointerType === "mouse" && event.button !== 0) return;
  if (!state.availableWeeks.length) return;
  weekSwipe = { id: event.pointerId, x: event.clientX, y: event.clientY, at: Date.now() };
}

function finishWeekSwipe(event) {
  const start = weekSwipe;
  weekSwipe = null;
  if (!start || start.id !== event.pointerId) return;
  const dx = event.clientX - start.x;
  const dy = event.clientY - start.y;
  // Only a deliberate horizontal drag switches weeks; taps and vertical
  // scrolling must keep working exactly as before.
  const direction = swipeWeekDelta({ dx, dy, duration: Date.now() - start.at });
  if (!direction) return;
  changeWeek(direction);
}

function handleImport() {
  const text = elements.importTextarea.value.trim();
  elements.importError.textContent = "";
  try {
    consumeApiText(text);
    closeDialog(elements.importDialog);
    elements.importTextarea.value = "";
    toast("导入成功，已保存到本机");
    maybePromptFirstSyncPermissionGuide();
  } catch (error) {
    elements.importError.textContent = `无法解析：${error.message}`;
  }
}

async function loginFromUi() {
  const wasExamView = state.view === "exams";
  const wasGradeView = state.view === "grades";
  try {
    showLoading("正在打开学校统一认证…");
    await login();
  } catch (error) {
    const message = error.message || String(error);
    if (wasExamView) {
      state.examError = message;
      renderExams();
    } else if (wasGradeView) {
      state.gradeError = message;
      renderGrades();
    } else {
      showError(message, "登录未完成");
    }
  } finally {
    finishLoading();
  }
}

elements.loginBtn.addEventListener("click", loginFromUi);
elements.examLogin.addEventListener("click", loginFromUi);
elements.gradeLogin.addEventListener("click", loginFromUi);
elements.backBtn.addEventListener("click", () => setView("schedule"));
elements.syncBtn.addEventListener("click", refreshCurrentView);
elements.examRefresh.addEventListener("click", () => syncExams());
elements.examAdd.addEventListener("click", () => openExamDialog());
elements.examList.addEventListener("click", handleExamListAction);
elements.subtabExam?.addEventListener("click", () => switchScheduleSubTab("exams"));
elements.subtabTask?.addEventListener("click", () => switchScheduleSubTab("tasks"));
elements.taskAdd?.addEventListener("click", () => openTaskDialog());
elements.taskList?.addEventListener("click", handleTaskListClick);
elements.taskForm?.addEventListener("submit", handleTaskSubmit);
elements.closeTaskDialog?.addEventListener("click", () => {
  state.editingTaskId = null;
  closeDialog(elements.taskDialog);
});
elements.taskMilestoneChips?.addEventListener("click", (event) => {
  const btn = event.target.closest(".task-milestone-chip");
  if (!btn) return;
  const active = !btn.classList.contains("active");
  btn.classList.toggle("active", active);
  btn.setAttribute("aria-pressed", String(active));
});
elements.gradeRefresh.addEventListener("click", () => syncGrades());
elements.customScheduleBtn.addEventListener("click", () => setView("custom"));
for (const control of [
  elements.courseLeadMinutes,
  elements.examLeadMinutes,
  elements.courseAfterStartMinutes,
  elements.dailyReminderDuration,
]) {
  control.addEventListener("input", handleReminderRangeInput);
  control.addEventListener("change", handleReminderRangeChange);
}
elements.dailyReminderTime.addEventListener(
  "change",
  handleDailyReminderTimeChange,
);
elements.resetReminders.addEventListener("click", resetReminders);
elements.backgroundChoose.addEventListener("click", openBackgroundPicker);
elements.backgroundAdjust.addEventListener("click", openBackgroundAdjustment);
elements.backgroundClear.addEventListener("click", resetBackgroundSettings);
elements.backgroundAdjustClose.addEventListener("click", () =>
  leaveBackgroundAdjustment({ save: false }),
);
elements.backgroundAdjustCancel.addEventListener("click", () =>
  leaveBackgroundAdjustment({ save: false }),
);
elements.backgroundAdjustApply.addEventListener("click", () =>
  leaveBackgroundAdjustment({ save: true }),
);
elements.backgroundAdjustReset.addEventListener("click", () => {
  if (!state.backgroundAdjusting) return;
  applyBackgroundTransform(state.backgroundSettings.scale, 0, 0);
});
elements.backgroundFileInput.addEventListener("change", () => {
  const [file] = elements.backgroundFileInput.files || [];
  elements.backgroundFileInput.value = "";
  void handleBrowserBackgroundFile(file);
});
window.addEventListener("popstate", () => {
  if (state.backgroundAdjustIgnorePop) {
    state.backgroundAdjustIgnorePop = false;
    return;
  }
  if (state.backgroundAdjusting) {
    leaveBackgroundAdjustment({ save: false, fromHistory: true });
    return;
  }
});


Object.assign(appActions, {
  ensureCourseAnchor,
  fallbackCourseAnchor,
  isCoursePast,
  mondayForDisplayWeek,
  normalizeCustomRule,
  refreshCourseOccurrences,
  render,
  renderAccount,
  saveExamState,
  saveState,
  setView,
  syncFocusSchedule,
  syncWidgetSnapshot,
  updateScheduleSubTabBadges,
  weekDayMetadata,
});

bindPersonalizeEvents();
bindPickerEvents();

elements.addCustomCourse.addEventListener("click", openCustomCourseDialog);
elements.customCourseForm.addEventListener("submit", handleCustomCourseSubmit);
for (const segmented of document.querySelectorAll("[data-segmented-target]")) {
  segmented.addEventListener("click", (event) => {
    const button = event.target.closest("[data-segmented-value]");
    if (!button) return;
    const input = document.getElementById(segmented.dataset.segmentedTarget);
    if (!input) return;
    setSegmentedValue(input, button.dataset.segmentedValue);
    input.dispatchEvent(new Event("change", { bubbles: true }));
  });
}
elements.customCourseRepeat.addEventListener("change", () => {
  const weekly = elements.customCourseRepeat.value === "weekly";
  elements.customCourseEndRow.classList.toggle("hidden", !weekly);
  elements.customCourseEndDate.required = weekly;
});
elements.customCourseStartPeriod.addEventListener(
  "change",
  updateCustomCoursePeriodHint,
);
elements.customCourseEndPeriod.addEventListener(
  "change",
  updateCustomCoursePeriodHint,
);
elements.customCourseList.addEventListener("click", (event) => {
  const button = event.target.closest("[data-rule-action]");
  if (!button) return;
  if (button.dataset.ruleAction === "delete-weeks") {
    openDeleteWeeksDialog(button.dataset.ruleId);
  }
  if (button.dataset.ruleAction === "delete-all") {
    deleteCustomRule(button.dataset.ruleId);
  }
});
elements.hiddenSchoolList.addEventListener("click", (event) => {
  const button = event.target.closest("[data-restore-hidden]");
  if (button) restoreHiddenCourse(button.dataset.restoreHidden);
});
elements.restoreAllSchool.addEventListener("click", restoreAllHiddenCourses);
elements.confirmDeleteCourse.addEventListener("click", confirmDeleteCustomWeeks);
elements.confirmRestoreSchool.addEventListener(
  "click",
  confirmRestorePendingSchoolCourses,
);
elements.keepHiddenSchool.addEventListener("click", () => {
  state.pendingRestoreHidden = [];
  closeDialog(elements.restoreSchoolDialog);
});
elements.examForm.addEventListener("submit", handleExamSubmit);
elements.deleteCourseOccurrence.addEventListener(
  "click",
  deleteActiveCourseOccurrence,
);
elements.weekendToggle?.addEventListener("click", () => {
  const collapsed = elements.timetableGrid.classList.contains("is-weekdays-only");
  if (collapsed) {
    saveWeekendMode("show");
  } else {
    const days = weekDayMetadata(state.selectedWeek);
    const weekExams = examsForDays(state.exams, days);
    const examsByDate = new Map();
    for (const exam of weekExams) {
      if (!examsByDate.has(exam.date)) examsByDate.set(exam.date, []);
      examsByDate.get(exam.date).push(exam);
    }
    const hasWeekend = weekHasWeekendActivity(state.currentWeekCourses, days, examsByDate);
    saveWeekendMode(hasWeekend ? "hide" : "auto");
  }
  render();
});
elements.todayBanner?.addEventListener("click", (event) => {
  const chip = event.target.closest("[data-today-index]");
  if (!chip) return;
  const item = state.todayItems[Number(chip.dataset.todayIndex)];
  if (!item) return;
  if (item.kind === "exam" && item.exam) {
    openExamDetailsFromSchedule(item.exam.id);
  } else if (item.kind === "task") {
    switchScheduleSubTab("tasks");
    setView("exams");
  } else if (item.kind === "course" && item.course) {
    showCourseDialog(item.course);
  }
});
elements.timetableCard.addEventListener("pointerdown", startWeekSwipe);
elements.timetableCard.addEventListener("pointerup", finishWeekSwipe);
elements.timetableCard.addEventListener("pointercancel", () => {
  weekSwipe = null;
});
elements.focusWeekStrip.addEventListener("click", (event) => {
  const button = event.target.closest("[data-week]");
  if (!button) return;
  state.selectedWeek = Number(button.dataset.week);
  render();
  updateFocusWeekChip();
  persistSelection();
});
elements.focusSceneControl?.addEventListener("click", (event) => {
  const button = event.target.closest("[data-focus-scene]");
  if (!button) return;
  setFocusTestScene(button.dataset.focusScene);
});
elements.focusTest.addEventListener("click", () => {
  const api = window.GDUTSchedule;
  const scene = state.focusTestScene || "course";
  if (scene === "exam") {
    try {
      const ok = api?.showExamFocusTest?.();
      toast(
        ok
          ? "考试测试提醒已发出，请查看状态栏与通知栏"
          : "当前环境无法发送考试测试提醒，请检查通知权限",
      );
      setTimeout(refreshFocusStatus, 350);
    } catch {
      toast("考试测试发送失败");
    }
    return;
  }
  if (scene === "tomorrow") {
    try {
      const ok = api?.showCourseDayFocusTest?.();
      toast(
        ok
          ? "明日课程测试提醒已发出，请查看状态栏与通知栏"
          : "当前环境无法发送明日课程测试提醒，请检查通知权限",
      );
      setTimeout(refreshFocusStatus, 350);
    } catch {
      toast("明日课程测试发送失败");
    }
    return;
  }
  if (!api?.showFocusTest) {
    toast("当前预览环境没有原生提醒接口");
    return;
  }
  try {
    const ok = api.showFocusTest();
    const status = state.focusStatus;
    toast(
      ok
        ? status && !status.ready
          ? `当前未满足上岛条件（${status.conclusionLabel || "权限未开放"}），测试会显示为普通横幅`
          : "课前测试提醒已发出，请查看状态栏与通知栏"
        : "系统拒绝发送测试通知，请先开启通知权限",
    );
    setTimeout(refreshFocusStatus, 350);
  } catch {
    toast("测试通知发送失败");
  }
});
elements.focusCancel.addEventListener("click", () => {
  try {
    window.GDUTSchedule?.cancelFocusTest?.();
    toast("测试提醒已收起");
    setTimeout(refreshFocusStatus, 350);
  } catch {
    toast("无法收起测试通知");
  }
});
elements.focusBgChecklist?.addEventListener("click", handlePermissionChecklistClick);
elements.focusIslandChecklist?.addEventListener("click", handlePermissionChecklistClick);
elements.permissionGuideList?.addEventListener("click", handlePermissionChecklistClick);
elements.minePermissionBannerAction?.addEventListener("click", () => {
  if (elements.minePermissionBannerAction?.dataset.bannerAction === "wizard") {
    openIslandWizardDialog();
    return;
  }
  openPermissionGuideDialog();
});
elements.closeIslandWizard?.addEventListener("click", () => {
  markDeliveryWizardSeen();
  closeDialog(elements.islandWizardDialog);
});
elements.islandWizardLater?.addEventListener("click", () => {
  markDeliveryWizardSeen();
  closeDialog(elements.islandWizardDialog);
});
elements.islandWizardApply?.addEventListener("click", applyIslandWizardChoice);
elements.wizardOptNative?.addEventListener("click", () => {
  state.wizardDraftMode = "native";
  renderIslandWizardDialog();
});
elements.wizardOptCalendar?.addEventListener("click", () => {
  state.wizardDraftMode = "calendar";
  renderIslandWizardDialog();
});
elements.wizardDedupToggle?.addEventListener("click", () => {
  state.permissionGuide.dedupNativeWhenCalendar =
    state.permissionGuide.dedupNativeWhenCalendar === false;
  savePermissionGuideState();
  renderIslandWizardDialog();
  renderCalendarSyncCard();
  syncFocusSchedule();
});
elements.calendarDedupToggle?.addEventListener("click", () => {
  state.permissionGuide.dedupNativeWhenCalendar =
    state.permissionGuide.dedupNativeWhenCalendar === false;
  savePermissionGuideState();
  renderCalendarSyncCard();
  if (state.focusStatus) renderPermissionGuideUi(state.focusStatus);
  syncFocusSchedule();
  toast(
    state.permissionGuide.dedupNativeWhenCalendar
      ? "已开启防重复弹窗，课前/考前仅由系统日历提醒"
      : "已关闭防重复弹窗，将同时保留 App 与系统日历双提醒",
  );
});
elements.calendarModeWizardBtn?.addEventListener("click", () => openIslandWizardDialog());
$("#close-permission-guide")?.addEventListener("click", () =>
  closeDialog(elements.permissionGuideDialog),
);
elements.permissionGuideLater?.addEventListener("click", () =>
  closeDialog(elements.permissionGuideDialog),
);
elements.permissionGuideDone?.addEventListener("click", () =>
  closeDialog(elements.permissionGuideDialog),
);
elements.focusOpenSettings?.addEventListener("click", () => triggerPermissionAction("notifications"));
elements.focusBackgroundSettings?.addEventListener("click", () => triggerPermissionAction("autostart"));
elements.focusExactSettings?.addEventListener("click", () => triggerPermissionAction("exactAlarm"));
elements.focusBatterySettings?.addEventListener("click", () => triggerPermissionAction("battery"));
window.addEventListener("focus", () => {
  if (
    state.view === "mine" ||
    !elements.permissionGuideDialog?.classList.contains("hidden")
  ) {
    refreshFocusStatus();
  }
});
elements.timetableGrid.addEventListener("click", (event) => {
  const stackButton = event.target.closest("[data-stack-direction]");
  if (stackButton) {
    event.preventDefault();
    event.stopPropagation();
    switchTimetableStack(stackButton.closest(".block-stack"));
    return;
  }
  const examDayBadge = event.target.closest(".exam-day-badge");
  if (examDayBadge) {
    switchScheduleSubTab("exams");
    setView("exams");
    return;
  }
  const taskHead = event.target.closest(".day-head.has-task");
  if (taskHead) {
    switchScheduleSubTab("tasks");
    setView("exams");
    return;
  }
  const examHead = event.target.closest(".day-head.has-exam");
  if (examHead) {
    switchScheduleSubTab("exams");
    setView("exams");
    return;
  }
  const examBlock = event.target.closest(".exam-block[data-exam-id]");
  if (examBlock) {
    openExamDetailsFromSchedule(examBlock.dataset.examId);
    return;
  }
  const block = event.target.closest(".course-block[data-course-index]");
  if (!block) return;
  showCourseDialog(state.currentWeekCourses[Number(block.dataset.courseIndex)]);
});
elements.timetableGrid.addEventListener("keydown", (event) => {
  if (event.key !== "Enter" && event.key !== " ") return;
  if (event.target.closest("[data-stack-direction]")) return;
  const examDayBadge = event.target.closest(".exam-day-badge");
  if (examDayBadge) {
    switchScheduleSubTab("exams");
    setView("exams");
    return;
  }
  const taskHead = event.target.closest(".day-head.has-task");
  if (taskHead) {
    switchScheduleSubTab("tasks");
    setView("exams");
    return;
  }
  const examHead = event.target.closest(".day-head.has-exam");
  if (examHead) {
    switchScheduleSubTab("exams");
    setView("exams");
    return;
  }
  const examBlock = event.target.closest(".exam-block[data-exam-id]");
  if (examBlock) {
    event.preventDefault();
    openExamDetailsFromSchedule(examBlock.dataset.examId);
    return;
  }
  const block = event.target.closest(".course-block[data-course-index]");
  if (!block) return;
  event.preventDefault();
  showCourseDialog(state.currentWeekCourses[Number(block.dataset.courseIndex)]);
});
elements.clearData.addEventListener("click", async () => {
  const confirmed = await requestConfirmation({
    kicker: "清除本地数据",
    title: "清除这台设备上的全部数据？",
    message:
      "课表、自定义课程、考试、DDL 事项、成绩、个性化背景与登录会话都会从本机移除。学校教务系统中的数据不会改变。",
    detailTitle: "清除后无法撤销",
    detailMeta: "如需恢复课表，可重新登录学校教务同步",
    confirmLabel: "清除本地数据",
  });
  if (!confirmed) return;
  state.dataEpoch += 1;
  localStorage.removeItem(STORAGE_KEY);
  localStorage.removeItem(EXAM_STORAGE_KEY);
  localStorage.removeItem(GRADE_STORAGE_KEY);
  localStorage.removeItem(TASKS_STORAGE_KEY);
  localStorage.removeItem(REMINDER_STORAGE_KEY);
  localStorage.removeItem(WEEKEND_STORAGE_KEY);
  localStorage.removeItem(BACKGROUND_STORAGE_KEY);
  localStorage.removeItem(PERMISSION_GUIDE_STORAGE_KEY);
  state.permissionGuide = {
    autostartConfirmed: false,
    islandConfirmed: false,
    firstSyncPrompted: false,
  };
  state.semester = SEMESTER;
  state.schoolCourses = [];
  state.customCourseRules = [];
  state.hiddenSchoolCourses = [];
  state.courses = [];
  state.anchor = null;
  state.selectedWeek = null;
  state.fetchedAt = null;
  state.authenticated = false;
  state.hasSynced = false;
  state.autoRefreshPending = false;
  state.error = "";
  state.officialExams = [];
  state.customExams = [];
  state.exams = [];
  state.expandedExamIds.clear();
  state.examFetchedAt = null;
  state.examAuthenticated = false;
  state.examHasSynced = false;
  state.examError = "";
  state.tasks = [];
  state.tasksLoaded = true;
  state.grades = [];
  state.gradeFetchedAt = null;
  state.gradeAuthenticated = false;
  state.gradeHasSynced = false;
  state.gradeError = "";
  state.weekendMode = "auto";
  state.reminderSettings = { ...DEFAULT_REMINDER_SETTINGS };
  state.examStateLoaded = true;
  state.gradeStateLoaded = true;
  resetBackgroundSettings({ silent: true });
  localStorage.removeItem(BACKGROUND_STORAGE_KEY);
  appActions.resetWidgetAppearanceUi?.();
  try {
    if (window.GDUTSchedule?.clearLocalNativeData) {
      window.GDUTSchedule.clearLocalNativeData();
    } else {
      window.GDUTSchedule?.clearSessionCookies?.();
      window.GDUTSchedule?.clearBackgroundMedia?.();
      window.GDUTSchedule?.clearWidgetBackgroundImage?.();
      window.GDUTSchedule?.unpinTaskIsland?.("");
    }
  } catch {
    // Ignore non-Android preview
  }
  state.calendarSync.lastKnownSyncedTotal = 0;
  lastAutoCalendarPayloadJson = "";
  saveCalendarSyncPrefs();
  syncFocusSchedule({ skipCalendarAutoSync: true });
  refreshCalendarSyncStatus();
  if (state.focusStatus) renderPermissionGuideUi(state.focusStatus);
  render();
  renderExams();
  renderTasks();
  updateScheduleSubTabBadges();
  renderGrades();
  renderCustomSchedule();
  renderPersonalize();
  setTimeout(() => refreshFocusStatus(), 350);
  toast("本地数据、背景与登录会话已清除");
});
elements.importBtn.addEventListener("click", () => openDialog(elements.importDialog));
$("#close-course").addEventListener("click", () => closeDialog(elements.courseDialog));
$("#course-confirm").addEventListener("click", () => closeDialog(elements.courseDialog));
$("#close-import").addEventListener("click", () => closeDialog(elements.importDialog));
$("#confirm-import").addEventListener("click", handleImport);
$("#close-custom-course").addEventListener("click", () =>
  closeDialog(elements.customCourseDialog),
);
$("#close-delete-weeks").addEventListener("click", () =>
  closeDialog(elements.deleteWeeksDialog),
);
$("#close-restore-school").addEventListener("click", () => {
  state.pendingRestoreHidden = [];
  closeDialog(elements.restoreSchoolDialog);
});
$("#close-exam-dialog").addEventListener("click", () => {
  state.editingExamId = null;
  closeDialog(elements.examDialog);
});
$("#about-btn").addEventListener("click", () => openDialog(elements.aboutDialog));
$("#close-about").addEventListener("click", () => closeDialog(elements.aboutDialog));
$("#about-confirm").addEventListener("click", () => closeDialog(elements.aboutDialog));
$("#close-sync-update")?.addEventListener("click", () => {
  elements.syncUpdateDialog.classList.remove("is-stacked");
  closeDialog(elements.syncUpdateDialog);
});
elements.syncUpdateDismiss?.addEventListener("click", () => {
  elements.syncUpdateDialog.classList.remove("is-stacked");
  closeDialog(elements.syncUpdateDialog);
});
elements.syncUpdateGoExams?.addEventListener("click", () => {
  elements.syncUpdateDialog.classList.remove("is-stacked");
  closeDialog(elements.syncUpdateDialog);
  setView("exams");
});
elements.syncUpdateGoGrades?.addEventListener("click", () => {
  elements.syncUpdateDialog.classList.remove("is-stacked");
  closeDialog(elements.syncUpdateDialog);
  setView("grades");
});

elements.confirmCancel.addEventListener("click", () => settleConfirmation(false));
elements.confirmAccept.addEventListener("click", () => settleConfirmation(true));
elements.confirmDialog.addEventListener("click", (event) => {
  if (event.target === elements.confirmDialog) settleConfirmation(false);
});
function dismissTopDialog() {
  if (!elements.confirmDialog.classList.contains("hidden")) {
    settleConfirmation(false);
    return true;
  }
  if (!elements.pickerDialog.classList.contains("hidden")) {
    closePicker();
    return true;
  }
  if (!elements.backgroundAdjustDialog.classList.contains("hidden")) {
    leaveBackgroundAdjustment({ save: false });
    return true;
  }
  if (!elements.widgetBgPreviewDialog.classList.contains("hidden")) {
    if (appActions.closeWidgetBgPreview) {
      appActions.closeWidgetBgPreview({ discard: true });
    } else {
      window.GDUTSchedule?.discardWidgetBackgroundDraft?.();
      closeDialog(elements.widgetBgPreviewDialog);
    }
    return true;
  }
  const openDialogs = [
    ...document.querySelectorAll(".dialog-backdrop:not(.hidden)"),
  ];
  if (!openDialogs.length) return false;
  const topDialog =
    openDialogs.find((el) => el.classList.contains("is-stacked")) ||
    openDialogs[openDialogs.length - 1];
  if (topDialog === elements.examDialog) state.editingExamId = null;
  if (topDialog === elements.taskDialog) state.editingTaskId = null;
  if (topDialog === elements.restoreSchoolDialog) state.pendingRestoreHidden = [];
  if (topDialog === elements.syncUpdateDialog) {
    elements.syncUpdateDialog.classList.remove("is-stacked");
  }
  if (topDialog === elements.appUpdateDialog && appUpdateState.downloading) {
    toast("已转入后台下载更新，可在通知栏查看进度");
  }
  closeDialog(topDialog);
  return true;
}

document.addEventListener("keydown", (event) => {
  if (event.key === "Escape") {
    if (dismissTopDialog()) {
      event.preventDefault();
    }
  }
});
document.addEventListener("click", (event) => {
  const trigger = event.target.closest("[data-picker-target]");
  if (!trigger) return;
  event.preventDefault();
  openPicker(trigger);
});

for (const backdrop of [
  elements.courseDialog,
  elements.customCourseDialog,
  elements.deleteWeeksDialog,
  elements.restoreSchoolDialog,
  elements.examDialog,
  elements.taskDialog,
  elements.importDialog,
  elements.aboutDialog,
  elements.backgroundAdjustDialog,
  elements.syncUpdateDialog,
  elements.permissionGuideDialog,
  elements.islandWizardDialog,
]) {
  backdrop?.addEventListener("click", (event) => {
    if (event.target !== backdrop) return;
    if (backdrop === elements.backgroundAdjustDialog) {
      leaveBackgroundAdjustment({ save: false });
      return;
    }
    if (backdrop === elements.examDialog) state.editingExamId = null;
    if (backdrop === elements.taskDialog) state.editingTaskId = null;
    if (backdrop === elements.restoreSchoolDialog) state.pendingRestoreHidden = [];
    if (backdrop === elements.syncUpdateDialog) {
      elements.syncUpdateDialog.classList.remove("is-stacked");
    }
    if (backdrop === elements.islandWizardDialog) {
      markDeliveryWizardSeen();
    }
    closeDialog(backdrop);
  });
}

for (const button of document.querySelectorAll(".dock-item")) {
  button.addEventListener("click", () => setView(button.dataset.view));
}

function runAfterFirstPaint(callback) {
  const scheduleIdle = () => {
    if (typeof window.requestIdleCallback === "function") {
      window.requestIdleCallback(callback, { timeout: 1200 });
    } else {
      window.setTimeout(callback, 80);
    }
  };
  if (typeof window.requestAnimationFrame === "function") {
    window.requestAnimationFrame(scheduleIdle);
  } else {
    window.setTimeout(scheduleIdle, 0);
  }
}

function hydrateStartupState() {
  ensureTasksLoaded();
  const tasksChanged = syncNativeCompletedTasks();
  updateScheduleSubTabBadges();
  let needsRender = tasksChanged;
  if (loadExamState() && state.exams.length) {
    const visibleDates = new Set(
      weekDayMetadata(state.selectedWeek || 1)
        .map((day) => day.dateKey)
        .filter(Boolean),
    );
    const hasVisibleWeekExam = state.exams.some((exam) =>
      visibleDates.has(exam.date),
    );
    if (hasVisibleWeekExam) needsRender = true;
  }
  if (needsRender) render();
  window.setTimeout(() => {
    syncFocusSchedule();
    if (!window.GDUTSchedule?.syncFocusEvents) {
      syncWidgetSnapshot();
    }
  }, 600);
  if (window.GDUTSchedule?.requestCalendarSyncStatus) {
    window.setTimeout(() => {
      refreshCalendarSyncStatus();
    }, 1200);
  }
  if (
    !upgradeWizardCheckScheduled &&
    window.GDUTSchedule?.requestFocusStatus &&
    state.courses.length > 0 &&
    state.permissionGuide.deliveryWizardVersion < DELIVERY_WIZARD_VERSION
  ) {
    upgradeWizardCheckScheduled = true;
    window.setTimeout(() => {
      maybePromptIslandWizard({ trigger: "upgrade" });
    }, 550);
  }
}

function handleNativeTasksSynced() {
  if (syncNativeCompletedTasks()) {
    render();
    renderTasks();
    updateScheduleSubTabBadges();
    syncFocusSchedule();
    syncWidgetSnapshot();
  }
}

const CALENDAR_SYNC_PREF_KEY = "gdut-calendar-sync-prefs-v1";
let activeCalendarSyncRequestId = null;
let calendarSyncTimeoutId = null;
let autoCalendarSyncTimer = null;
let lastAutoCalendarPayloadJson = "";

function loadCalendarSyncPrefs() {
  try {
    const raw = localStorage.getItem(CALENDAR_SYNC_PREF_KEY);
    if (!raw) return;
    const parsed = JSON.parse(raw);
    if (typeof parsed.includeCourses === "boolean") {
      state.calendarSync.includeCourses = parsed.includeCourses;
    }
    if (typeof parsed.includeExams === "boolean") {
      state.calendarSync.includeExams = parsed.includeExams;
    }
    if (typeof parsed.includeTasks === "boolean") {
      state.calendarSync.includeTasks = parsed.includeTasks;
    }
    if (Number.isFinite(Number(parsed.selectedCalendarId))) {
      state.calendarSync.selectedCalendarId = Number(parsed.selectedCalendarId);
    }
    if (Number.isFinite(Number(parsed.lastKnownSyncedTotal))) {
      state.calendarSync.lastKnownSyncedTotal = Math.max(0, Number(parsed.lastKnownSyncedTotal));
    }
  } catch {
    // Ignore malformed local preferences.
  }
}

function saveCalendarSyncPrefs() {
  try {
    localStorage.setItem(
      CALENDAR_SYNC_PREF_KEY,
      JSON.stringify({
        includeCourses: Boolean(state.calendarSync.includeCourses),
        includeExams: Boolean(state.calendarSync.includeExams),
        includeTasks: Boolean(state.calendarSync.includeTasks),
        selectedCalendarId: Number(state.calendarSync.selectedCalendarId) || -1,
        lastKnownSyncedTotal: Math.max(0, Number(state.calendarSync.lastKnownSyncedTotal) || 0),
      }),
    );
  } catch {
    // Ignore storage quota errors.
  }
}

function buildCalendarPayloadSnapshot() {
  loadExamState();
  ensureTasksLoaded();
  const { includeCourses, includeExams, includeTasks, selectedCalendarId } = state.calendarSync;
  const { courseLeadMinutes, examLeadMinutes } = getCalendarSyncReminderMinutes();
  const events = buildCalendarSyncEvents(state.courses, state.exams, {
    tasks: state.tasks,
    firstWeekMonday: mondayForDisplayWeek(1),
    includeCourses,
    includeExams,
    includeTasks,
    courseLeadMinutes,
    examLeadMinutes,
    now: new Date(),
  });
  return {
    events,
    payload: JSON.stringify({
      calendarId: selectedCalendarId > 0 ? selectedCalendarId : -1,
      events,
    }),
  };
}

function flushAutoCalendarSync() {
  autoCalendarSyncTimer = null;
  if (state.calendarSync.busy) return;
  const api = window.GDUTSchedule;
  if (!api?.syncToSystemCalendarAuto) return;
  try {
    const { payload } = buildCalendarPayloadSnapshot();
    if (payload === lastAutoCalendarPayloadJson) return;
    lastAutoCalendarPayloadJson = payload;
    api.syncToSystemCalendarAuto(payload);
  } catch {
    // Silent auto-sync must never break normal app flows.
  }
}

function scheduleAutoCalendarSync() {
  if (!window.GDUTSchedule?.syncToSystemCalendarAuto) return;
  if (autoCalendarSyncTimer !== null) clearTimeout(autoCalendarSyncTimer);
  autoCalendarSyncTimer = setTimeout(flushAutoCalendarSync, 650);
}

function resetCalendarClearArm() {
  if (state.calendarSync.clearTimer) {
    clearTimeout(state.calendarSync.clearTimer);
    state.calendarSync.clearTimer = null;
  }
  state.calendarSync.clearArmed = false;
  if (elements.calendarClearBtn) {
    elements.calendarClearBtn.textContent = "清除已同步日程";
    elements.calendarClearBtn.classList.remove("calendar-clear-armed");
  }
}

function formatCalendarSyncTimestamp(timestamp) {
  if (!Number.isFinite(timestamp) || timestamp <= 0) return "";
  const d = new Date(timestamp);
  if (Number.isNaN(d.getTime())) return "";
  const now = new Date();
  const sameDay =
    d.getFullYear() === now.getFullYear() &&
    d.getMonth() === now.getMonth() &&
    d.getDate() === now.getDate();
  const hm = `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
  if (sameDay) return `今天 ${hm}`;
  return `${d.getMonth() + 1}/${d.getDate()} ${hm}`;
}

function getCalendarSyncReminderMinutes() {
  const settings = state.reminderSettings || DEFAULT_REMINDER_SETTINGS;
  return {
    courseLeadMinutes: Number(settings.leadMinutes ?? 30),
    examLeadMinutes: Number(settings.examLeadMinutes ?? 30),
  };
}

function resolveSelectedCalendarFromStatus(status) {
  const calendars = Array.isArray(status?.calendars) ? status.calendars : [];
  if (!calendars.length) return null;
  const preferredId =
    state.calendarSync.selectedCalendarId > 0
      ? state.calendarSync.selectedCalendarId
      : Number(status?.targetCalendarId || -1);
  return calendars.find((item) => Number(item.id) === preferredId) || calendars[0];
}

function renderCalendarSyncCard() {
  if (!elements.calendarSyncCard) return;
  const cal = state.calendarSync;
  const status = cal.status;
  const isNative = Boolean(window.GDUTSchedule?.syncToSystemCalendar);
  const brand = resolveBrandGuide(state.focusStatus);
  const rec = resolveIslandRecommendation(state.focusStatus);
  const effectiveMode = getEffectiveDeliveryMode(state.focusStatus);
  const isOrigin = brand.family === "originos";
  const isCalendarPrimary = effectiveMode === "calendar";

  elements.calendarSyncCard.classList.toggle("is-primary-route", isCalendarPrimary);

  if (elements.calendarSyncKicker) {
    elements.calendarSyncKicker.textContent =
      rec.recommended === "calendar"
        ? isOrigin
          ? "本机推荐 · vivo 原子岛通道"
          : `本机推荐 · ${rec.expectLabel}`
        : isCalendarPrimary
          ? "当前主通道 · 系统日历"
          : "系统日历联动（可选备份）";
  }
  if (elements.calendarSyncCopy) {
    elements.calendarSyncCopy.textContent = isOrigin
      ? "将剩余课程与考试写入手机自带日历。vivo 系统日历自带白名单，到点可直接触发原子岛与锁屏卡片；重复同步自动去重更新，不会改动你的私人日程。"
      : "将剩余课程与考试写入手机自带日历，可在系统日历、锁屏日程或穿戴设备中统一查看提醒；重复同步自动去重更新，不会改动你的私人日程。";
  }

  if (elements.calendarSyncCourses) {
    elements.calendarSyncCourses.classList.toggle("is-selected", cal.includeCourses);
    elements.calendarSyncCourses.setAttribute("aria-pressed", cal.includeCourses ? "true" : "false");
  }
  if (elements.calendarSyncExams) {
    elements.calendarSyncExams.classList.toggle("is-selected", cal.includeExams);
    elements.calendarSyncExams.setAttribute("aria-pressed", cal.includeExams ? "true" : "false");
  }
  if (elements.calendarSyncTasks) {
    elements.calendarSyncTasks.classList.toggle("is-selected", cal.includeTasks);
    elements.calendarSyncTasks.setAttribute("aria-pressed", cal.includeTasks ? "true" : "false");
  }

  const { courseLeadMinutes, examLeadMinutes } = getCalendarSyncReminderMinutes();
  if (elements.calendarSyncLead) {
    elements.calendarSyncLead.textContent = `课前 ${courseLeadMinutes} 分钟 · 考前 ${examLeadMinutes} 分钟 · DDL 按节点`;
  }

  const calendars = Array.isArray(status?.calendars) ? status.calendars : [];
  const activeCal = resolveSelectedCalendarFromStatus(status);
  if (elements.calendarSyncTarget) {
    elements.calendarSyncTarget.textContent =
      activeCal?.name ||
      status?.targetCalendarName ||
      (isOrigin ? "自动选择 vivo 本地日历" : "自动选择系统本地日历");
  }
  if (elements.calendarSyncSwitch) {
    elements.calendarSyncSwitch.classList.toggle("hidden", calendars.length <= 1);
  }

  const syncedTotal = Number(status?.syncedTotal || 0);
  const syncedCourses = Number(status?.syncedCourseCount || 0);
  const syncedExams = Number(status?.syncedExamCount || 0);
  const syncedTasks = Number(status?.syncedTaskCount || 0);
  const hasSynced = syncedTotal > 0;
  const permissionRevoked = Boolean(isNative && hasSynced && status?.hasPermission === false);
  const autoOn = Boolean(status?.autoSyncEnabled);

  if (elements.calendarSyncPill) {
    elements.calendarSyncPill.textContent = cal.busy
      ? "同步中…"
      : permissionRevoked
        ? "权限已关"
        : hasSynced
          ? autoOn
            ? "自动同步中"
            : "已同步"
          : isNative
            ? "未同步"
            : "App 专属";
    elements.calendarSyncPill.classList.toggle(
      "calendar-sync-pill-ready",
      hasSynced && !cal.busy && !permissionRevoked,
    );
  }

  if (elements.calendarSyncStatus) {
    if (cal.busy) {
      elements.calendarSyncStatus.textContent = "正在读写系统日历…";
    } else if (permissionRevoked) {
      elements.calendarSyncStatus.textContent = `日历权限已关闭（原有 ${syncedTotal} 条日程暂无法自动更新）`;
    } else if (hasSynced) {
      const parts = [];
      if (syncedCourses > 0) parts.push(`${syncedCourses} 节课程`);
      if (syncedExams > 0) parts.push(`${syncedExams} 场考试`);
      if (syncedTasks > 0) parts.push(`${syncedTasks} 项 DDL`);
      const countText = parts.length ? parts.join(" · ") : `${syncedTotal} 条日程`;
      const timeText = formatCalendarSyncTimestamp(Number(status?.lastSyncAt || 0));
      elements.calendarSyncStatus.textContent = timeText
        ? `已写入 ${countText}（${timeText}）`
        : `已写入 ${countText}`;
    } else {
      elements.calendarSyncStatus.textContent = isNative
        ? "尚未同步到系统日历"
        : "请在 Android App 中一键同步，或下方导出 .ics";
    }
  }

  if (elements.calendarSyncBtn) {
    const noSelection = !cal.includeCourses && !cal.includeExams && !cal.includeTasks;
    elements.calendarSyncBtn.disabled = cal.busy || noSelection;
    elements.calendarSyncBtn.textContent = cal.busy
      ? "正在写入系统日历…"
      : hasSynced
        ? "重新同步更新日程"
        : "一键同步到系统日历";
  }

  if (elements.calendarDedupRow) {
    const showDedup = isNative && (hasSynced || isCalendarPrimary);
    elements.calendarDedupRow.classList.toggle("hidden", !showDedup);
    if (elements.calendarDedupToggle) {
      const dedupOn = state.permissionGuide.dedupNativeWhenCalendar !== false;
      elements.calendarDedupToggle.classList.toggle("is-on", dedupOn);
      elements.calendarDedupToggle.setAttribute("aria-checked", dedupOn ? "true" : "false");
    }
  }

  if (elements.calendarClearBtn) {
    elements.calendarClearBtn.classList.toggle("hidden", !isNative || !hasSynced);
    elements.calendarClearBtn.disabled = cal.busy;
  }

  if (elements.calendarSyncError) {
    elements.calendarSyncError.textContent = cal.error || "";
  }
}

function handleCalendarSyncNativeEvent(event) {
  const detail = event?.detail;
  if (!detail || typeof detail !== "object") return;
  const prevDedup = isCalendarPrimaryDedupActive();
  const effectiveSyncedTotal =
    detail.hasPermission === false ? 0 : Number(detail.syncedTotal || 0);
  if (detail.action === "auto-sync") {
    state.calendarSync.status = detail;
    if (state.calendarSync.lastKnownSyncedTotal !== effectiveSyncedTotal) {
      state.calendarSync.lastKnownSyncedTotal = effectiveSyncedTotal;
      saveCalendarSyncPrefs();
    }
    renderCalendarSyncCard();
    if (state.focusStatus) renderPermissionGuideUi(state.focusStatus);
    syncFocusSchedule({ skipCalendarAutoSync: true });
    return;
  }
  if (
    activeCalendarSyncRequestId &&
    detail.requestId &&
    detail.requestId !== activeCalendarSyncRequestId
  ) {
    return;
  }
  if (calendarSyncTimeoutId) {
    clearTimeout(calendarSyncTimeoutId);
    calendarSyncTimeoutId = null;
  }
  activeCalendarSyncRequestId = null;
  state.calendarSync.busy = false;
  state.calendarSync.status = detail;
  if (state.calendarSync.lastKnownSyncedTotal !== effectiveSyncedTotal) {
    state.calendarSync.lastKnownSyncedTotal = effectiveSyncedTotal;
    saveCalendarSyncPrefs();
  }

  const activeCal = resolveSelectedCalendarFromStatus(detail);
  if (activeCal && state.calendarSync.selectedCalendarId <= 0) {
    state.calendarSync.selectedCalendarId = Number(activeCal.id);
    saveCalendarSyncPrefs();
  }

  if (detail.action === "status") {
    if (prevDedup !== isCalendarPrimaryDedupActive()) {
      syncFocusSchedule({ skipCalendarAutoSync: true });
    }
  } else if (detail.action === "sync") {
    if (detail.ok) {
      state.calendarSync.error = "";
      if (!state.permissionGuide.deliveryMode) {
        state.permissionGuide.deliveryMode = "calendar";
        savePermissionGuideState();
      }
      resetCalendarClearArm();
      const parts = [];
      if (detail.syncedCourseCount > 0) parts.push(`${detail.syncedCourseCount} 节课程`);
      if (detail.syncedExamCount > 0) parts.push(`${detail.syncedExamCount} 场考试`);
      if (detail.syncedTaskCount > 0) parts.push(`${detail.syncedTaskCount} 项 DDL`);
      const summary = parts.length ? parts.join("、") : `${detail.writtenCount || 0} 条日程`;
      const expected = Number(detail.expectedCount || 0);
      const written = Number(detail.writtenCount || 0);
      if (expected > 0 && written < expected) {
        toast(`已同步 ${written}/${expected} 条到「${detail.targetCalendarName || "系统日历"}」（部分被系统日历忽略）`);
      } else {
        toast(`已同步 ${summary}到「${detail.targetCalendarName || "系统日历"}」，后续变更将自动更新`);
      }
      syncFocusSchedule({ skipCalendarAutoSync: true });
    } else {
      state.calendarSync.error = detail.error || "同步系统日历失败，请稍后重试。";
      toast(state.calendarSync.error);
    }
  } else if (detail.action === "clear") {
    resetCalendarClearArm();
    if (detail.ok) {
      state.calendarSync.error = "";
      lastAutoCalendarPayloadJson = "";
      toast("已清除本 App 同步的系统日历日程");
      syncFocusSchedule({ skipCalendarAutoSync: true });
    } else {
      state.calendarSync.error = detail.error || "清除失败，请稍后重试。";
      toast(state.calendarSync.error);
    }
  }

  renderCalendarSyncCard();
  if (state.focusStatus) {
    renderPermissionGuideUi(state.focusStatus);
  }
}

function refreshCalendarSyncStatus() {
  const api = window.GDUTSchedule;
  if (!api?.requestCalendarSyncStatus) {
    renderCalendarSyncCard();
    return;
  }
  const requestId = `cal-${Date.now()}-${Math.floor(Math.random() * 1000)}`;
  try {
    api.requestCalendarSyncStatus(requestId);
  } catch {
    renderCalendarSyncCard();
  }
}

function syncCurrentScheduleToCalendar() {
  if (state.calendarSync.busy) return;
  const { includeCourses, includeExams, includeTasks } = state.calendarSync;
  if (!includeCourses && !includeExams && !includeTasks) {
    toast("请至少勾选课程、考试或待办 DDL 中的一项");
    return;
  }
  const { events, payload } = buildCalendarPayloadSnapshot();
  if (!events.length) {
    state.calendarSync.error = "当前没有未结束的课程、考试或待办 DDL 可同步。";
    renderCalendarSyncCard();
    toast("暂无剩余日程可同步");
    return;
  }

  const api = window.GDUTSchedule;
  if (!api?.syncToSystemCalendar) {
    state.calendarSync.error = "一键直写系统日历仅在 Android App 内生效；可点下方「导出带提醒 .ics」。";
    renderCalendarSyncCard();
    toast("请在 Android App 中使用一键同步");
    return;
  }

  const requestId = `cal-${Date.now()}-${Math.floor(Math.random() * 1000)}`;
  activeCalendarSyncRequestId = requestId;
  state.calendarSync.busy = true;
  state.calendarSync.error = "";
  resetCalendarClearArm();
  renderCalendarSyncCard();

  if (calendarSyncTimeoutId) clearTimeout(calendarSyncTimeoutId);
  calendarSyncTimeoutId = setTimeout(() => {
    if (activeCalendarSyncRequestId !== requestId) return;
    activeCalendarSyncRequestId = null;
    state.calendarSync.busy = false;
    state.calendarSync.error = "系统日历响应超时，请稍后再试。";
    renderCalendarSyncCard();
  }, 30_000);

  try {
    lastAutoCalendarPayloadJson = payload;
    api.syncToSystemCalendar(payload, requestId);
  } catch {
    clearTimeout(calendarSyncTimeoutId);
    calendarSyncTimeoutId = null;
    activeCalendarSyncRequestId = null;
    state.calendarSync.busy = false;
    state.calendarSync.error = "无法调用系统日历接口，请稍后重试。";
    renderCalendarSyncCard();
  }
}

function clearSyncedSystemCalendar() {
  if (state.calendarSync.busy) return;
  if (!state.calendarSync.clearArmed) {
    state.calendarSync.clearArmed = true;
    if (elements.calendarClearBtn) {
      elements.calendarClearBtn.textContent = "再点一次确认清除";
      elements.calendarClearBtn.classList.add("calendar-clear-armed");
    }
    state.calendarSync.clearTimer = setTimeout(resetCalendarClearArm, 3500);
    return;
  }

  resetCalendarClearArm();
  const api = window.GDUTSchedule;
  if (!api?.clearSystemCalendar) return;

  const requestId = `cal-${Date.now()}-${Math.floor(Math.random() * 1000)}`;
  activeCalendarSyncRequestId = requestId;
  state.calendarSync.busy = true;
  state.calendarSync.error = "";
  renderCalendarSyncCard();

  if (calendarSyncTimeoutId) clearTimeout(calendarSyncTimeoutId);
  calendarSyncTimeoutId = setTimeout(() => {
    if (activeCalendarSyncRequestId !== requestId) return;
    activeCalendarSyncRequestId = null;
    state.calendarSync.busy = false;
    state.calendarSync.error = "清除日历超时，请重试。";
    renderCalendarSyncCard();
  }, 12_000);

  try {
    api.clearSystemCalendar(requestId);
  } catch {
    clearTimeout(calendarSyncTimeoutId);
    calendarSyncTimeoutId = null;
    activeCalendarSyncRequestId = null;
    state.calendarSync.busy = false;
    state.calendarSync.error = "无法调用系统日历清除接口。";
    renderCalendarSyncCard();
  }
}

function exportCalendarIcsFile() {
  loadExamState();
  ensureTasksLoaded();
  const { includeCourses, includeExams, includeTasks } = state.calendarSync;
  const courses = includeCourses ? state.courses : [];
  const exams = includeExams ? state.exams : [];
  const tasks = includeTasks ? state.tasks : [];
  if (!courses.length && !exams.length && !tasks.length) {
    toast("暂无可导出的课程、考试或待办 DDL");
    return;
  }
  const { courseLeadMinutes, examLeadMinutes } = getCalendarSyncReminderMinutes();
  const ics = toIcs(courses, mondayForDisplayWeek(1), {
    exams,
    tasks,
    courseLeadMinutes,
    examLeadMinutes,
    includeAlarms: true,
  });
  const filename = `gdut-schedule-${state.semester || SEMESTER}.ics`;
  if (window.GDUTSchedule?.exportIcsFile) {
    const started = window.GDUTSchedule.exportIcsFile(filename, ics);
    toast(started ? "请选择保存位置，保存后用系统日历打开即可导入" : "导出日历文件失败");
    return;
  }
  try {
    const blob = new Blob([ics], { type: "text/calendar;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    toast("已导出带提醒的 .ics 日历文件");
  } catch {
    toast("导出日历文件失败");
  }
}

function cycleTargetCalendar() {
  const calendars = Array.isArray(state.calendarSync.status?.calendars)
    ? state.calendarSync.status.calendars
    : [];
  if (calendars.length <= 1) return;
  const active = resolveSelectedCalendarFromStatus(state.calendarSync.status);
  const currentIndex = calendars.findIndex((item) => Number(item.id) === Number(active?.id));
  const next = calendars[(currentIndex + 1) % calendars.length];
  if (!next) return;
  state.calendarSync.selectedCalendarId = Number(next.id);
  saveCalendarSyncPrefs();
  renderCalendarSyncCard();
  lastAutoCalendarPayloadJson = "";
  const hadSynced = Number(state.calendarSync.status?.syncedTotal || 0) > 0;
  scheduleAutoCalendarSync();
  toast(
    hadSynced
      ? `已切换为「${next.name}」，正在把日程迁移过去…`
      : `已切换目标日历：${next.name}`,
  );
}

window.addEventListener("gdut-calendar-sync", handleCalendarSyncNativeEvent);

elements.calendarSyncCourses?.addEventListener("click", () => {
  state.calendarSync.includeCourses = !state.calendarSync.includeCourses;
  saveCalendarSyncPrefs();
  renderCalendarSyncCard();
  syncFocusSchedule();
});

elements.calendarSyncExams?.addEventListener("click", () => {
  state.calendarSync.includeExams = !state.calendarSync.includeExams;
  saveCalendarSyncPrefs();
  renderCalendarSyncCard();
  syncFocusSchedule();
});

elements.calendarSyncTasks?.addEventListener("click", () => {
  state.calendarSync.includeTasks = !state.calendarSync.includeTasks;
  saveCalendarSyncPrefs();
  renderCalendarSyncCard();
  syncFocusSchedule();
});

elements.calendarSyncSwitch?.addEventListener("click", cycleTargetCalendar);
elements.calendarSyncBtn?.addEventListener("click", syncCurrentScheduleToCalendar);
elements.calendarExportIcsBtn?.addEventListener("click", exportCalendarIcsFile);
elements.calendarClearBtn?.addEventListener("click", clearSyncedSystemCalendar);

elements.focusCalendarBridgeBtn?.addEventListener("click", () => {
  if (!elements.calendarSyncCard) return;
  elements.calendarSyncCard.scrollIntoView({ behavior: "smooth", block: "center" });
  elements.calendarSyncCard.classList.add("is-highlighted");
  setTimeout(() => elements.calendarSyncCard?.classList.remove("is-highlighted"), 1600);
});

window.onNativeTasksUpdated = handleNativeTasksSynced;
window.onNativeFocusResume = () => {
  const fromPermissionJump = state.pendingPermissionReturn;
  state.pendingPermissionReturn = false;
  if (
    fromPermissionJump ||
    state.view === "mine" ||
    !elements.permissionGuideDialog?.classList.contains("hidden")
  ) {
    refreshFocusStatus({
      onReady() {
        if (fromPermissionJump) {
          toast("权限状态已自动刷新");
        }
      },
    });
    if (state.view === "mine") {
      refreshCalendarSyncStatus();
    }
  }
};

let lastActiveDateKey = localDateKey(new Date());

document.addEventListener("visibilitychange", () => {
  const bgVideo = elements.appBackgroundMedia?.querySelector("video");
  if (document.hidden) {
    if (bgVideo && !bgVideo.paused) bgVideo.pause();
    syncWidgetSnapshot();
    return;
  }
  if (bgVideo && bgVideo.paused) {
    bgVideo.play?.().catch?.(() => {});
  }
  const todayKey = localDateKey(new Date());
  if (todayKey !== lastActiveDateKey) {
    lastActiveDateKey = todayKey;
    render();
    renderTasks();
    syncFocusSchedule();
    syncWidgetSnapshot();
  }
  handleNativeTasksSynced();
  if (
    state.permissionGuide.deliveryMode === "calendar" &&
    window.GDUTSchedule?.requestCalendarSyncStatus
  ) {
    refreshCalendarSyncStatus();
  }
});

function formatSemesterHeading(code = SEMESTER) {
  const match = String(code || "").match(/^(\d{4})(\d{2})$/);
  if (!match) return "当前学期";
  const year = Number(match[1]);
  if (match[2] === "01") return `${year} 秋季学期`;
  if (match[2] === "02") return `${year + 1} 春季学期`;
  return `${year} 第 ${Number(match[2])} 学期`;
}

for (const node of document.querySelectorAll("[data-semester-label]")) {
  node.textContent = formatSemesterHeading(SEMESTER);
}

initializeTheme();
loadPermissionGuideState();
loadCalendarSyncPrefs();
setFocusTestScene("course");
state.weekendMode = loadWeekendMode();
syncBackgroundPreviewRatio();
loadState();
loadCustomizationSettings();
render();
setView("schedule");
for (const eventName of ["resize", "orientationchange"]) {
  window.addEventListener(eventName, syncBackgroundPreviewRatio, {
    passive: true,
  });
}
window.visualViewport?.addEventListener("resize", syncBackgroundPreviewRatio, {
  passive: true,
});
runAfterFirstPaint(hydrateStartupState);
initAppUpdateChecker();
window.setInterval(() => {
  if (state.view === "schedule" && !document.hidden) {
    refreshScheduleTemporalStyles();
    renderTodayBanner(state.availableWeeks.length > 0);
  }
}, 60_000);

window.__gdutHandleBack = () => {
  if (dismissTopDialog()) {
    return true;
  }
  if (state.view === "custom") {
    setView("schedule");
    return true;
  }
  if (state.view === "personalize") {
    setView("mine");
    return true;
  }
  return false;
};

const APP_UPDATE_STORAGE_KEY = "gdut-app-update-meta-v1";
const APP_UPDATE_SILENT_INTERVAL_MS = 24 * 60 * 60 * 1000;
const appUpdateState = {
  checking: false,
  downloading: false,
  downloadPercent: 0,
  activeCheckId: null,
  activeDownloadId: null,
  silentRequest: false,
  latest: null,
  downloadedReady: false,
};

function formatUpdateBytes(bytes) {
  const n = Number(bytes || 0);
  if (!Number.isFinite(n) || n <= 0) return "0 KB";
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(2)} MB`;
  return `${Math.max(1, Math.round(n / 1024))} KB`;
}

function setDockMineUpdateDot(visible) {
  if (!elements.dockMineDot) return;
  elements.dockMineDot.classList.toggle("hidden", !visible);
}

function renderAppUpdateCard() {
  const latest = appUpdateState.latest;
  const hasUpdate = Boolean(latest?.ok && latest?.hasUpdate);
  setDockMineUpdateDot(hasUpdate);
  if (elements.appUpdateCheckBtn) {
    elements.appUpdateCheckBtn.disabled = appUpdateState.checking;
    elements.appUpdateCheckBtn.textContent = appUpdateState.downloading
      ? `下载中 ${appUpdateState.downloadPercent}%`
      : appUpdateState.checking
        ? "检查中…"
        : hasUpdate
          ? "查看更新"
          : "检查更新";
  }
  if (elements.appUpdatePill) {
    elements.appUpdatePill.classList.toggle("is-update-available", hasUpdate || appUpdateState.downloading);
    elements.appUpdatePill.classList.toggle(
      "is-update-latest",
      Boolean(latest?.ok && !latest?.hasUpdate && !appUpdateState.downloading),
    );
    if (appUpdateState.downloading) {
      elements.appUpdatePill.textContent = `下载中 ${appUpdateState.downloadPercent}%`;
    } else if (appUpdateState.checking) {
      elements.appUpdatePill.textContent = "检测中";
    } else if (hasUpdate) {
      elements.appUpdatePill.textContent = `发现 v${latest.latestVersionName}`;
    } else if (latest?.ok) {
      elements.appUpdatePill.textContent = "已是最新";
    }
  }
  if (elements.appUpdateSub) {
    if (appUpdateState.downloading) {
      elements.appUpdateSub.textContent =
        `正在后台下载 v${latest?.latestVersionName || ""}（${appUpdateState.downloadPercent}%），点击可查看进度或取消`;
    } else if (appUpdateState.checking) {
      elements.appUpdateSub.textContent = "正在通过国内 CDN / GitHub 通道检查更新…";
    } else if (hasUpdate) {
      elements.appUpdateSub.textContent =
        `检测到新版本 v${latest.latestVersionName}（来源：${latest.source || "在线通道"}），点击一键下载安装`;
    } else if (latest?.ok) {
      elements.appUpdateSub.textContent =
        `当前 v${latest.currentVersionName || "最新"} 已是最新版本（来源：${latest.source || "在线通道"}）`;
    } else if (latest?.error) {
      elements.appUpdateSub.textContent = latest.error;
    }
  }
}

function openAppUpdateDialog(info) {
  if (!info || !elements.appUpdateDialog) return;
  if (elements.appUpdateDialogKicker) {
    elements.appUpdateDialogKicker.textContent = info.hasUpdate ? "发现新版本" : "版本信息";
  }
  if (elements.appUpdateDialogTitle) {
    elements.appUpdateDialogTitle.textContent =
      info.releaseTitle || `广工课表 v${info.latestVersionName || ""}`;
  }
  if (elements.appUpdateDialogMeta) {
    const sizeText = info.sizeBytes > 0 ? ` · 约 ${formatUpdateBytes(info.sizeBytes)}` : "";
    elements.appUpdateDialogMeta.textContent =
      `当前 v${info.currentVersionName || "—"} → 最新 v${info.latestVersionName || "—"}${sizeText}`;
  }
  if (elements.appUpdateNotesList) {
    const notes = Array.isArray(info.notes) && info.notes.length
      ? info.notes
      : ["包含最新功能改进与问题修复。"];
    elements.appUpdateNotesList.innerHTML = notes
      .map((line) => `<li>${escapeHtml(line)}</li>`)
      .join("");
  }
  if (elements.appUpdateDialogError) {
    elements.appUpdateDialogError.textContent = "";
  }
  if (appUpdateState.downloading) {
    if (elements.appUpdateProgress) elements.appUpdateProgress.classList.remove("hidden");
    if (elements.appUpdateActions) elements.appUpdateActions.classList.add("hidden");
    if (elements.appUpdateBusyActions) elements.appUpdateBusyActions.classList.remove("hidden");
  } else {
    if (elements.appUpdateProgress) {
      elements.appUpdateProgress.classList.toggle("hidden", !appUpdateState.downloadedReady);
    }
    if (!appUpdateState.downloadedReady && elements.appUpdateProgressFill) {
      elements.appUpdateProgressFill.style.width = "0%";
    }
    if (elements.appUpdateActions) {
      elements.appUpdateActions.classList.remove("hidden");
    }
    if (elements.appUpdateBusyActions) {
      elements.appUpdateBusyActions.classList.add("hidden");
    }
    if (elements.appUpdateDownloadBtn) {
      const hasUrls = Array.isArray(info.downloadUrls) && info.downloadUrls.length > 0;
      elements.appUpdateDownloadBtn.classList.toggle("hidden", !hasUrls);
      elements.appUpdateDownloadBtn.textContent = appUpdateState.downloadedReady
        ? "立即安装"
        : "立即更新";
      elements.appUpdateDownloadBtn.disabled = false;
    }
  }
  openDialog(elements.appUpdateDialog);
}

function cancelAppUpdateDownloadIfBusy() {
  if (!appUpdateState.downloading) return;
  appUpdateState.downloading = false;
  appUpdateState.downloadPercent = 0;
  appUpdateState.activeDownloadId = null;
  window.GDUTSchedule?.cancelAppUpdateDownload?.();
  if (elements.appUpdateProgress) elements.appUpdateProgress.classList.add("hidden");
  if (elements.appUpdateActions) elements.appUpdateActions.classList.remove("hidden");
  if (elements.appUpdateBusyActions) elements.appUpdateBusyActions.classList.add("hidden");
  renderAppUpdateCard();
}

function requestAppUpdateCheck({ silent = false } = {}) {
  const api = window.GDUTSchedule;
  if (!api?.checkAppUpdate) {
    if (!silent) toast("检查更新仅在 Android App 内可用");
    return;
  }
  if (appUpdateState.downloading && appUpdateState.latest) {
    if (!silent) openAppUpdateDialog(appUpdateState.latest);
    return;
  }
  if (appUpdateState.checking) {
    if (!silent) {
      appUpdateState.silentRequest = false;
      toast("正在检查更新，请稍候…");
    }
    return;
  }
  if (!silent && appUpdateState.latest?.ok && appUpdateState.latest?.hasUpdate) {
    openAppUpdateDialog(appUpdateState.latest);
    return;
  }

  const requestId = `upd-${Date.now()}-${Math.floor(Math.random() * 1000)}`;
  appUpdateState.checking = true;
  appUpdateState.activeCheckId = requestId;
  appUpdateState.silentRequest = Boolean(silent);
  renderAppUpdateCard();
  try {
    api.checkAppUpdate(requestId);
  } catch {
    appUpdateState.checking = false;
    appUpdateState.activeCheckId = null;
    renderAppUpdateCard();
    if (!silent) toast("无法发起更新检测，请稍后重试");
  }
}

function startAppUpdateDownload() {
  const latest = appUpdateState.latest;
  const api = window.GDUTSchedule;
  if (!latest || !api?.downloadAppUpdate) return;
  if (appUpdateState.downloadedReady && api.installPendingAppUpdate) {
    api.installPendingAppUpdate();
    return;
  }
  const urls = Array.isArray(latest.downloadUrls) ? latest.downloadUrls : [];
  if (!urls.length) {
    openUpdateReleaseInBrowser();
    return;
  }

  const requestId = `upd-${Date.now()}-${Math.floor(Math.random() * 1000)}`;
  appUpdateState.downloading = true;
  appUpdateState.downloadPercent = 0;
  appUpdateState.downloadedReady = false;
  appUpdateState.activeDownloadId = requestId;
  renderAppUpdateCard();
  if (elements.appUpdateDialogError) elements.appUpdateDialogError.textContent = "";
  if (elements.appUpdateProgress) elements.appUpdateProgress.classList.remove("hidden");
  if (elements.appUpdateActions) elements.appUpdateActions.classList.add("hidden");
  if (elements.appUpdateBusyActions) elements.appUpdateBusyActions.classList.remove("hidden");
  if (elements.appUpdateProgressStatus) {
    elements.appUpdateProgressStatus.textContent = "正在连接国内加速通道…";
  }
  if (elements.appUpdateProgressPct) elements.appUpdateProgressPct.textContent = "0%";
  if (elements.appUpdateProgressFill) elements.appUpdateProgressFill.style.width = "0%";
  if (elements.appUpdateProgressBytes) {
    elements.appUpdateProgressBytes.textContent =
      latest.sizeBytes > 0 ? `0 KB / ${formatUpdateBytes(latest.sizeBytes)}` : "0 KB";
  }
  if (elements.appUpdateProgressVerify) {
    elements.appUpdateProgressVerify.textContent = latest.sha256
      ? "完成后将自动校验 SHA-256"
      : "正在下载安装包";
  }
  try {
    api.downloadAppUpdate(requestId, JSON.stringify(urls), latest.sha256 || "");
  } catch {
    cancelAppUpdateDownloadIfBusy();
    if (elements.appUpdateDialogError) {
      elements.appUpdateDialogError.textContent = "无法启动下载，请点击「浏览器下载」。";
    }
  }
}

function openUpdateReleaseInBrowser() {
  const url =
    appUpdateState.latest?.releaseUrl ||
    "https://github.com/Qiudoumd/gdut-schedule/releases/latest";
  if (window.GDUTSchedule?.openExternalUrl) {
    window.GDUTSchedule.openExternalUrl(url);
  } else {
    window.open(url, "_blank", "noopener");
  }
}

function handleAppUpdateNativeEvent(event) {
  const detail = event?.detail;
  if (!detail || typeof detail !== "object") return;
  const action = detail.action;

  if (action === "check") {
    if (appUpdateState.activeCheckId && detail.requestId && detail.requestId !== appUpdateState.activeCheckId) {
      return;
    }
    const wasSilent = appUpdateState.silentRequest;
    appUpdateState.checking = false;
    appUpdateState.activeCheckId = null;
    appUpdateState.silentRequest = false;
    appUpdateState.latest = detail;
    if (detail.ok) {
      safeStorageSet(
        APP_UPDATE_STORAGE_KEY,
        JSON.stringify({ checkedAt: Date.now(), hasUpdate: Boolean(detail.hasUpdate) }),
      );
    }
    renderAppUpdateCard();
    if (!wasSilent) {
      if (detail.ok && detail.hasUpdate) {
        openAppUpdateDialog(detail);
      } else if (detail.ok) {
        toast(`当前 v${detail.currentVersionName || ""} 已是最新版本`);
      } else {
        toast(detail.error || "检查更新失败，请稍后重试");
      }
    }
    return;
  }

  if (action === "progress") {
    if (!appUpdateState.downloading || detail.requestId !== appUpdateState.activeDownloadId) return;
    const pct = Math.max(0, Math.min(100, Number(detail.percent || 0)));
    appUpdateState.downloadPercent = pct;
    renderAppUpdateCard();
    if (elements.appUpdateProgressStatus && detail.statusText) {
      elements.appUpdateProgressStatus.textContent = detail.statusText;
    }
    if (elements.appUpdateProgressPct) {
      elements.appUpdateProgressPct.textContent = `${pct}%`;
    }
    if (elements.appUpdateProgressFill) {
      elements.appUpdateProgressFill.style.width = `${pct}%`;
    }
    if (elements.appUpdateProgressBytes) {
      const dl = formatUpdateBytes(detail.downloadedBytes);
      const total = detail.totalBytes > 0
        ? formatUpdateBytes(detail.totalBytes)
        : appUpdateState.latest?.sizeBytes > 0
          ? formatUpdateBytes(appUpdateState.latest.sizeBytes)
          : "";
      elements.appUpdateProgressBytes.textContent = total ? `${dl} / ${total}` : dl;
    }
    return;
  }

  if (action === "install") {
    if (detail.installState === "launched") {
      if (elements.appUpdateProgressStatus) {
        elements.appUpdateProgressStatus.textContent = "已调起系统安装器";
      }
      if (elements.appUpdateDownloadBtn) {
        elements.appUpdateDownloadBtn.textContent = "重新调起安装";
      }
      if (elements.appUpdateDialogError) {
        elements.appUpdateDialogError.textContent = "";
      }
    } else if (detail.installState === "need_install_permission") {
      if (elements.appUpdateProgressStatus) {
        elements.appUpdateProgressStatus.textContent = "请在系统设置允许安装应用，返回后将自动继续";
      }
      if (elements.appUpdateDownloadBtn) {
        elements.appUpdateDownloadBtn.textContent = "继续安装";
      }
    } else if (detail.installState === "missing_file") {
      appUpdateState.downloadedReady = false;
      if (elements.appUpdateDownloadBtn) {
        elements.appUpdateDownloadBtn.textContent = "重新下载更新";
      }
    }
    return;
  }

  if (action === "download") {
    if (appUpdateState.activeDownloadId && detail.requestId && detail.requestId !== appUpdateState.activeDownloadId) {
      return;
    }
    appUpdateState.downloading = false;
    appUpdateState.downloadPercent = detail.ok ? 100 : 0;
    appUpdateState.activeDownloadId = null;
    renderAppUpdateCard();
    if (elements.appUpdateBusyActions) elements.appUpdateBusyActions.classList.add("hidden");
    if (elements.appUpdateActions) elements.appUpdateActions.classList.remove("hidden");

    if (detail.cancelled) {
      if (elements.appUpdateProgress) elements.appUpdateProgress.classList.add("hidden");
      return;
    }
    if (detail.ok) {
      appUpdateState.downloadedReady = true;
      if (elements.appUpdateProgressFill) elements.appUpdateProgressFill.style.width = "100%";
      if (elements.appUpdateProgressPct) elements.appUpdateProgressPct.textContent = "100%";
      if (elements.appUpdateProgressVerify) {
        elements.appUpdateProgressVerify.textContent = detail.sha256Verified
          ? "SHA-256 校验通过 ✓"
          : "下载完成（系统安装时将校验签名）";
      }
      if (detail.installState === "need_install_permission") {
        if (elements.appUpdateProgressStatus) {
          elements.appUpdateProgressStatus.textContent = "请在系统设置允许安装应用，返回后将自动继续";
        }
        if (elements.appUpdateDownloadBtn) {
          elements.appUpdateDownloadBtn.textContent = "继续安装";
        }
        toast("请先开启「允许安装未知应用」，返回后自动安装");
      } else if (detail.installState === "launched") {
        if (elements.appUpdateProgressStatus) {
          elements.appUpdateProgressStatus.textContent = "已调起系统安装器";
        }
        if (elements.appUpdateDownloadBtn) {
          elements.appUpdateDownloadBtn.textContent = "重新调起安装";
        }
      } else if (detail.installState === "ready_background") {
        if (elements.appUpdateProgressStatus) {
          elements.appUpdateProgressStatus.textContent = "更新已下载完成，点击立即安装";
        }
        if (elements.appUpdateDownloadBtn) {
          elements.appUpdateDownloadBtn.textContent = "立即安装";
        }
      } else {
        if (elements.appUpdateDialogError) {
          elements.appUpdateDialogError.textContent = "安装包已就绪，但未能自动调起安装器，请点「重新调起安装」或使用浏览器下载。";
        }
        if (elements.appUpdateDownloadBtn) {
          elements.appUpdateDownloadBtn.textContent = "重新调起安装";
        }
      }
      return;
    }

    if (elements.appUpdateProgress) elements.appUpdateProgress.classList.add("hidden");
    const errMsg = detail.error || "下载失败，请点击「浏览器下载」手动安装。";
    if (elements.appUpdateDialogError) {
      elements.appUpdateDialogError.textContent = errMsg;
    }
    if (elements.appUpdateDialog?.classList.contains("hidden")) {
      toast(errMsg);
    }
  }
}

function initAppUpdateChecker() {
  window.addEventListener("gdut-app-update", handleAppUpdateNativeEvent);
  elements.appUpdateCheckBtn?.addEventListener("click", () => {
    requestAppUpdateCheck({ silent: false });
  });
  elements.closeAppUpdateDialog?.addEventListener("click", () => {
    const busy = appUpdateState.downloading;
    closeDialog(elements.appUpdateDialog);
    if (busy) toast("已转入后台下载更新，可在通知栏查看进度");
  });
  elements.appUpdateDialog?.addEventListener("click", (event) => {
    if (event.target === elements.appUpdateDialog) {
      const busy = appUpdateState.downloading;
      closeDialog(elements.appUpdateDialog);
      if (busy) toast("已转入后台下载更新，可在通知栏查看进度");
    }
  });
  elements.appUpdateDownloadBtn?.addEventListener("click", startAppUpdateDownload);
  elements.appUpdateCancelBtn?.addEventListener("click", cancelAppUpdateDownloadIfBusy);
  elements.appUpdateBrowserBtn?.addEventListener("click", openUpdateReleaseInBrowser);

  if (!window.GDUTSchedule?.checkAppUpdate) return;
  let shouldSilentCheck = true;
  try {
    const saved = JSON.parse(localStorage.getItem(APP_UPDATE_STORAGE_KEY) || "null");
    if (saved && Number.isFinite(saved.checkedAt)) {
      if (Date.now() - saved.checkedAt < APP_UPDATE_SILENT_INTERVAL_MS && !saved.hasUpdate) {
        shouldSilentCheck = false;
      }
    }
  } catch {
    // Run silent check safely.
  }
  if (shouldSilentCheck) {
    window.setTimeout(() => {
      requestAppUpdateCheck({ silent: true });
    }, 4000);
  }
}


