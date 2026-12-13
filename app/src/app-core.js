// Core shared state, DOM references, dialog/theme/storage helpers.
export const appActions = {};

export function detectDefaultSemester(now = new Date()) {
  const year = now.getFullYear();
  const month = now.getMonth() + 1;
  if (month >= 8) return `${year}01`;
  if (month === 1) return `${year - 1}01`;
  return `${year - 1}02`;
}

export const BASE_URL = "https://jxfw.gdut.edu.cn";
export const SEMESTER = detectDefaultSemester();
export const STORAGE_KEY = "gdut-schedule-v1";
export const EXAM_STORAGE_KEY = "gdut-exams-v1";
export const GRADE_STORAGE_KEY = "gdut-grades-v1";
export const THEME_STORAGE_KEY = "gdut-theme-mode";
export const WEEKEND_STORAGE_KEY = "gdut-weekend-mode";
export const REMINDER_STORAGE_KEY = "gdut-reminder-settings-v1";
export const BACKGROUND_STORAGE_KEY = "gdut-background-settings-v1";
export const STORAGE_VERSION = 3;
export const EXAM_STORAGE_VERSION = 2;
export const AUTO_REFRESH_MS = 12 * 60 * 60 * 1000;
export const EXAM_AUTO_REFRESH_MS = 6 * 60 * 60 * 1000;
export const GRADE_AUTO_REFRESH_MS = 6 * 60 * 60 * 1000;
export function fallbackSemesterStartMonday(semester = SEMESTER) {
  const match = String(semester || "").match(/^(\d{4})(\d{2})$/);
  const base = match
    ? match[2] === "02"
      ? new Date(Number(match[1]) + 1, 2, 1)
      : new Date(Number(match[1]), 8, 1)
    : new Date(2026, 7, 31);
  const weekday = base.getDay() || 7;
  base.setDate(base.getDate() - weekday + 1);
  return base;
}

export const SEMESTER_START_MONDAY = fallbackSemesterStartMonday(SEMESTER);
export const PICKER_WEEKDAYS = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"];
export const DEFAULT_REMINDER_SETTINGS = Object.freeze({
  leadMinutes: 30,
  examLeadMinutes: 30,
  afterStartMinutes: 5,
  dailyReminderTime: "18:00",
  dailyDisplayMinutes: 10,
});
export const DEFAULT_BACKGROUND_SETTINGS = Object.freeze({
  type: "default",
  uri: "",
  scale: 100,
  offsetX: 0,
  offsetY: 0,
  uiOpacity: 70,
  durationMs: 0,
  displayName: "",
});
export const VIEW_NAV_ORDER = {
  schedule: 0,
  custom: 1,
  exams: 2,
  grades: 3,
  mine: 4,
  personalize: 5,
};

export const state = {
  semester: SEMESTER,
  schoolCourses: [],
  customCourseRules: [],
  hiddenSchoolCourses: [],
  courses: [],
  anchor: null,
  selectedWeek: null,
  fetchedAt: null,
  view: "schedule",
  authenticated: false,
  hasSynced: false,
  error: "",
  focusStatus: null,
  focusTestScene: "course",
  permissionGuide: {
    autostartConfirmed: false,
    islandConfirmed: false,
    firstSyncPrompted: false,
    deliveryMode: "",
    dedupNativeWhenCalendar: true,
    deliveryWizardVersion: 0,
  },
  wizardDraftMode: "",
  pendingPermissionReturn: false,
  calendarSync: {
    includeCourses: true,
    includeExams: true,
    includeTasks: true,
    busy: false,
    clearArmed: false,
    clearTimer: null,
    selectedCalendarId: -1,
    lastKnownSyncedTotal: 0,
    status: null,
    error: "",
  },
  currentWeekCourses: [],
  availableWeeks: [],
  autoRefreshPending: false,
  syncing: false,
  loginPending: false,
  dataEpoch: 0,
  editingCustomRuleId: null,
  deleteWeeksRuleId: null,
  activeCourseOccurrence: null,
  pendingRestoreHidden: [],
  officialExams: [],
  customExams: [],
  exams: [],
  expandedExamIds: new Set(),
  examFetchedAt: null,
  examAuthenticated: false,
  examHasSynced: false,
  examError: "",
  examSyncing: false,
  examStateLoaded: false,
  editingExamId: null,
  tasks: [],
  tasksLoaded: false,
  scheduleSubTab: "exams",
  editingTaskId: null,
  grades: [],
  gradeFetchedAt: null,
  gradeAuthenticated: false,
  gradeHasSynced: false,
  gradeError: "",
  gradeSyncing: false,
  gradeStateLoaded: false,
  themeMode: "system",
  resolvedTheme: "light",
  weekendMode: "auto",
  todayItems: [],
  reminderSettings: { ...DEFAULT_REMINDER_SETTINGS },
  backgroundSettings: { ...DEFAULT_BACKGROUND_SETTINGS },
  backgroundPickerPending: false,
  backgroundAdjusting: false,
  backgroundAdjustSnapshot: null,
  backgroundAdjustIgnorePop: false,
  transientBackgroundUrl: "",
};

export const $ = (selector) => document.querySelector(selector);
export const elements = {
  pageTitle: $("#page-title"),
  scheduleView: $("#schedule-view"),
  customView: $("#custom-view"),
  examsView: $("#exams-view"),
  gradesView: $("#grades-view"),
  personalizeView: $("#personalize-view"),
  mineView: $("#mine-view"),
  backBtn: $("#back-btn"),
  syncBtn: $("#sync-btn"),
  loginBtn: $("#login-btn"),
  importBtn: $("#import-btn"),
  weekHeading: $("#week-heading"),
  weekRange: $("#week-range"),
  todayBanner: $("#today-banner"),
  timetableModeHint: $("#timetable-mode-hint"),
  weekendToggle: $("#weekend-toggle"),
  scheduleState: $("#schedule-state"),
  timetableGrid: $("#timetable-grid"),
  timetableCard: $(".timetable-card"),
  focusWeekStrip: $("#focus-week-strip"),
  recordCount: $("#record-count"),
  customScheduleBtn: $("#custom-schedule-btn"),
  addCustomCourse: $("#add-custom-course"),
  customCourseCount: $("#custom-course-count"),
  customHiddenCount: $("#custom-hidden-count"),
  customCourseList: $("#custom-course-list"),
  hiddenSchoolList: $("#hidden-school-list"),
  restoreAllSchool: $("#restore-all-school"),
  clearData: $("#clear-data"),
  accountStatus: $("#account-status"),
  syncStatus: $("#sync-status"),
  mineError: $("#mine-error"),
  lastSync: $("#last-sync"),
  examSummary: $("#exam-summary"),
  examAdd: $("#exam-add"),
  examRefresh: $("#exam-refresh"),
  examCount: $("#exam-count"),
  examLastSync: $("#exam-last-sync"),
  examState: $("#exam-state"),
  examLogin: $("#exam-login"),
  examList: $("#exam-list"),
  scheduleHeroTitle: $("#schedule-hero-title"),
  subtabExam: $("#subtab-exam"),
  subtabTask: $("#subtab-task"),
  examSubtabBadge: $("#exam-subtab-badge"),
  taskSubtabBadge: $("#task-subtab-badge"),
  examPanelWrap: $("#exam-panel-wrap"),
  taskPanelWrap: $("#task-panel-wrap"),
  taskAdd: $("#task-add"),
  taskCount: $("#task-count"),
  taskState: $("#task-state"),
  taskList: $("#task-list"),
  taskDialog: $("#task-dialog"),
  taskForm: $("#task-form"),
  closeTaskDialog: $("#close-task-dialog"),
  taskDialogTitle: $("#task-dialog-title"),
  taskTitleInput: $("#task-title-input"),
  taskCourseInput: $("#task-course-input"),
  taskDateInput: $("#task-date-input"),
  taskTimeInput: $("#task-time-input"),
  taskMilestoneChips: $("#task-milestone-chips"),
  taskNoteInput: $("#task-note-input"),
  taskFormError: $("#task-form-error"),
  gradeHeroKicker: $("#grade-hero-kicker"),
  gradeNatureFilter: $("#grade-nature-filter"),
  gradeCumulativeGpa: $("#grade-cumulative-gpa"),
  gradeCumulativeDetail: $("#grade-cumulative-detail"),
  gradeStatCredits: $("#grade-stat-credits"),
  gradeStatCourses: $("#grade-stat-courses"),
  gradeStatDetails: $("#grade-stat-details"),
  gradeTermNavCard: $("#grade-term-nav-card"),
  gradeTermChips: $("#grade-term-chips"),
  gradeSemesterViewport: $("#grade-semester-viewport"),
  gradeCount: $("#grade-count"),
  gradeLastSync: $("#grade-last-sync"),
  gradeState: $("#grade-state"),
  gradeLogin: $("#grade-login"),
  gradeSemesterList: $("#grade-semester-list"),
  gradeRefresh: $("#grade-refresh"),
  themeControl: $("#theme-control"),
  themeStatus: $("#theme-status"),
  themeDescription: $("#theme-description"),
  minePermissionBanner: $("#mine-permission-banner"),
  minePermissionBannerTitle: $("#mine-permission-banner-title"),
  minePermissionBannerSub: $("#mine-permission-banner-sub"),
  minePermissionBannerAction: $("#mine-permission-banner-action"),
  focusSupport: $("#focus-support"),
  focusBgProgress: $("#focus-bg-progress"),
  focusBgChecklist: $("#focus-bg-checklist"),
  focusIslandGroupTitle: $("#focus-island-group-title"),
  focusIslandProgress: $("#focus-island-progress"),
  focusIslandChecklist: $("#focus-island-checklist"),
  focusCalendarBridge: $("#focus-calendar-bridge"),
  focusCalendarBridgeTitle: $("#focus-calendar-bridge-title"),
  focusCalendarBridgeSub: $("#focus-calendar-bridge-sub"),
  focusCalendarBridgeBtn: $("#focus-calendar-bridge-btn"),
  calendarSyncCard: $("#calendar-sync-card"),
  calendarSyncKicker: $("#calendar-sync-kicker"),
  calendarSyncPill: $("#calendar-sync-pill"),
  calendarSyncCopy: $("#calendar-sync-copy"),
  calendarSyncCourses: $("#calendar-sync-courses"),
  calendarSyncExams: $("#calendar-sync-exams"),
  calendarSyncTasks: $("#calendar-sync-tasks"),
  calendarSyncLead: $("#calendar-sync-lead"),
  calendarSyncTarget: $("#calendar-sync-target"),
  calendarSyncSwitch: $("#calendar-sync-switch"),
  calendarSyncStatus: $("#calendar-sync-status"),
  calendarSyncBtn: $("#calendar-sync-btn"),
  calendarExportIcsBtn: $("#calendar-export-ics-btn"),
  calendarModeWizardBtn: $("#calendar-mode-wizard-btn"),
  calendarClearBtn: $("#calendar-clear-btn"),
  calendarDedupRow: $("#calendar-dedup-row"),
  calendarDedupToggle: $("#calendar-dedup-toggle"),
  calendarSyncError: $("#calendar-sync-error"),
  focusCard: $(".focus-card"),
  islandWizardDialog: $("#island-wizard-dialog"),
  closeIslandWizard: $("#close-island-wizard"),
  islandWizardDetectText: $("#island-wizard-detect-text"),
  islandWizardSubtitle: $("#island-wizard-subtitle"),
  wizardOptNative: $("#wizard-opt-native"),
  wizardOptCalendar: $("#wizard-opt-calendar"),
  wizardNativeTitle: $("#wizard-native-title"),
  wizardNativeTag: $("#wizard-native-tag"),
  wizardNativeDesc: $("#wizard-native-desc"),
  wizardNativeBullets: $("#wizard-native-bullets"),
  wizardCalendarTitle: $("#wizard-calendar-title"),
  wizardCalendarTag: $("#wizard-calendar-tag"),
  wizardCalendarDesc: $("#wizard-calendar-desc"),
  wizardCalendarBullets: $("#wizard-calendar-bullets"),
  wizardDedupRow: $("#wizard-dedup-row"),
  wizardDedupToggle: $("#wizard-dedup-toggle"),
  islandWizardLater: $("#island-wizard-later"),
  islandWizardApply: $("#island-wizard-apply"),
  focusTestExpect: $("#focus-test-expect"),
  focusSceneControl: $("#focus-scene-control"),
  focusAppVersion: $("#focus-app-version"),
  focusDevice: $("#focus-device"),
  focusProtocol: $("#focus-protocol"),
  focusIslandFeature: $("#focus-island-feature"),
  focusPermission: $("#focus-permission"),
  focusCustomPermission: $("#focus-custom-permission"),
  focusTemplate: $("#focus-template"),
  focusChannel: $("#focus-channel"),
  focusExactAlarm: $("#focus-exact-alarm"),
  focusBattery: $("#focus-battery"),
  focusTestState: $("#focus-test-state"),
  focusNext: $("#focus-next"),
  focusTest: $("#focus-test"),
  focusExamTest: $("#focus-exam-test"),
  focusCourseDayTest: $("#focus-course-day-test"),
  focusCancel: $("#focus-cancel"),
  focusOpenSettings: $("#focus-open-settings"),
  focusBackgroundSettings: $("#focus-background-settings"),
  focusExactSettings: $("#focus-exact-settings"),
  focusBatterySettings: $("#focus-battery-settings"),
  focusNotice: $("#focus-notice"),
  focusReminderSummary: $("#focus-reminder-summary"),
  permissionGuideDialog: $("#permission-guide-dialog"),
  permissionGuideTitle: $("#permission-guide-title"),
  permissionGuideSubtitle: $("#permission-guide-subtitle"),
  permissionGuideNote: $("#permission-guide-note"),
  permissionGuideList: $("#permission-guide-list"),
  permissionGuideLater: $("#permission-guide-later"),
  permissionGuideDone: $("#permission-guide-done"),
  dockMineDot: $("#dock-mine-dot"),
  appUpdateCard: $("#app-update-card"),
  appUpdatePill: $("#app-update-pill"),
  appUpdateSub: $("#app-update-sub"),
  appUpdateCheckBtn: $("#app-update-check-btn"),
  appUpdateDialog: $("#app-update-dialog"),
  closeAppUpdateDialog: $("#close-app-update-dialog"),
  appUpdateDialogKicker: $("#app-update-dialog-kicker"),
  appUpdateDialogTitle: $("#app-update-dialog-title"),
  appUpdateDialogMeta: $("#app-update-dialog-meta"),
  appUpdateNotesBox: $("#app-update-notes-box"),
  appUpdateNotesList: $("#app-update-notes-list"),
  appUpdateProgress: $("#app-update-progress"),
  appUpdateProgressStatus: $("#app-update-progress-status"),
  appUpdateProgressPct: $("#app-update-progress-pct"),
  appUpdateProgressFill: $("#app-update-progress-fill"),
  appUpdateProgressBytes: $("#app-update-progress-bytes"),
  appUpdateProgressVerify: $("#app-update-progress-verify"),
  appUpdateDialogError: $("#app-update-dialog-error"),
  appUpdateActions: $("#app-update-actions"),
  appUpdateBusyActions: $("#app-update-busy-actions"),
  appUpdateBrowserBtn: $("#app-update-browser-btn"),
  appUpdateDownloadBtn: $("#app-update-download-btn"),
  appUpdateCancelBtn: $("#app-update-cancel-btn"),
  appBackgroundMedia: $("#app-background-media"),
  appBackgroundBlur: $("#app-background-blur"),
  backgroundPreview: $("#background-preview"),
  backgroundPreviewImage: $("#background-preview-image"),
  backgroundPreviewVideo: $("#background-preview-video"),
  backgroundPreviewLabel: $("#background-preview-label"),
  backgroundPreviewWeek: $("#background-preview-week"),
  backgroundPreviewRange: $("#background-preview-range"),
  backgroundPreviewWeekStrip: $("#background-preview-week-strip"),
  backgroundPreviewCourseCount: $("#background-preview-course-count"),
  backgroundPreviewTimetable: $("#background-preview-timetable"),
  backgroundTypeStatus: $("#background-type-status"),
  backgroundStatus: $("#background-status"),
  backgroundChoose: $("#choose-background"),
  backgroundAdjust: $("#adjust-background"),
  backgroundClear: $("#clear-background"),
  backgroundAdjustDialog: $("#background-adjust-dialog"),
  backgroundAdjustClose: $("#close-background-adjust"),
  backgroundAdjustReset: $("#background-adjust-reset"),
  backgroundAdjustCancel: $("#background-adjust-cancel"),
  backgroundAdjustApply: $("#background-adjust-apply"),
  backgroundFileInput: $("#background-file-input"),
  uiOpacity: $("#ui-opacity"),
  uiOpacityValue: $("#ui-opacity-value"),
  widgetBgTypeStatus: $("#widget-bg-type-status"),
  widgetBgClear: $("#clear-widget-background"),
  widgetBgChoose: $("#choose-widget-background"),
  widgetBgPreviewBtn: $("#preview-widget-background"),
  widgetBgPreviewDialog: $("#widget-bg-preview-dialog"),
  closeWidgetBgPreview: $("#close-widget-bg-preview"),
  resetWidgetBgPreview: $("#reset-widget-bg-preview"),
  cancelWidgetBgPreview: $("#cancel-widget-bg-preview"),
  applyWidgetBgPreview: $("#apply-widget-bg-preview"),
  widgetPreviewStage: $("#widget-preview-stage"),
  widgetPreviewCard: $("#widget-preview-card"),
  widgetPreviewContent: $("#widget-preview-content"),
  widgetPreviewDots: $("#widget-preview-dots"),
  widgetPreviewTplBar: $("#widget-preview-tpl-bar"),
  widgetPreviewTplPrev: $("#widget-preview-prev-tpl"),
  widgetPreviewTplNext: $("#widget-preview-next-tpl"),
  widgetPreviewTplMeta: $("#widget-preview-tpl-meta"),
  widgetPreviewImg: $("#widget-preview-img"),
  widgetPreviewScrim: $("#widget-preview-scrim"),
  widgetPreviewScale: $("#widget-preview-scale"),
  widgetPreviewScaleValue: $("#widget-preview-scale-value"),
  widgetPreviewOpacity: $("#widget-preview-opacity"),
  widgetPreviewOpacityValue: $("#widget-preview-opacity-value"),
  widgetBgStatus: $("#widget-bg-status"),
  backgroundScaleControl: $("#background-scale-control"),
  backgroundScale: $("#background-scale"),
  backgroundScaleValue: $("#background-scale-value"),
  reminderSummary: $("#reminder-summary"),
  courseLeadMinutes: $("#course-lead-minutes"),
  courseLeadValue: $("#course-lead-value"),
  examLeadMinutes: $("#exam-lead-minutes"),
  examLeadValue: $("#exam-lead-value"),
  courseAfterStartMinutes: $("#course-after-start-minutes"),
  courseAfterStartValue: $("#course-after-start-value"),
  dailyReminderTime: $("#daily-reminder-time"),
  dailyReminderDuration: $("#daily-reminder-duration"),
  dailyReminderDurationValue: $("#daily-reminder-duration-value"),
  resetReminders: $("#reset-reminders"),
  courseDialog: $("#course-dialog"),
  courseDay: $("#course-day"),
  courseTitle: $("#course-title"),
  courseRoom: $("#course-room"),
  courseTime: $("#course-time"),
  courseTeacher: $("#course-teacher"),
  courseClasses: $("#course-classes"),
  courseContent: $("#course-content"),
  courseContentRow: $("#course-content-row"),
  deleteCourseOccurrence: $("#delete-course-occurrence"),
  customCourseDialog: $("#custom-course-dialog"),
  customCourseForm: $("#custom-course-form"),
  customCourseTitle: $("#custom-course-title"),
  customCourseName: $("#custom-course-name"),
  customCourseDate: $("#custom-course-date"),
  customCourseRepeat: $("#custom-course-repeat"),
  customCourseEndRow: $("#custom-course-end-row"),
  customCourseEndDate: $("#custom-course-end-date"),
  customCourseStartPeriod: $("#custom-course-start-period"),
  customCourseEndPeriod: $("#custom-course-end-period"),
  customCourseRoom: $("#custom-course-room"),
  customCourseTimeHint: $("#custom-course-time-hint"),
  customCourseError: $("#custom-course-error"),
  deleteWeeksDialog: $("#delete-weeks-dialog"),
  confirmDeleteCourse: $("#confirm-delete-weeks"),
  deleteWeeksTitle: $("#delete-weeks-title"),
  deleteWeeksList: $("#delete-weeks-list"),
  deleteWeeksError: $("#delete-weeks-error"),
  restoreSchoolDialog: $("#restore-school-dialog"),
  confirmRestoreSchool: $("#confirm-restore-school"),
  keepHiddenSchool: $("#keep-hidden-school"),
  restoreSchoolList: $("#restore-school-list"),
  examDialog: $("#exam-dialog"),
  examForm: $("#exam-form"),
  examDialogTitle: $("#exam-dialog-title"),
  examCourse: $("#exam-course"),
  examDate: $("#exam-date"),
  examStartTime: $("#exam-start-time"),
  examEndTime: $("#exam-end-time"),
  examLocation: $("#exam-location"),
  examFormError: $("#exam-form-error"),
  importDialog: $("#import-dialog"),
  importTextarea: $("#import-textarea"),
  importError: $("#import-error"),
  aboutDialog: $("#about-dialog"),
  confirmDialog: $("#confirm-dialog"),
  confirmKicker: $("#confirm-dialog-kicker"),
  confirmTitle: $("#confirm-dialog-title"),
  confirmMessage: $("#confirm-dialog-message"),
  confirmDetail: $("#confirm-dialog-detail"),
  confirmDetailTitle: $("#confirm-dialog-detail-title"),
  confirmDetailMeta: $("#confirm-dialog-detail-meta"),
  confirmCancel: $("#confirm-dialog-cancel"),
  confirmAccept: $("#confirm-dialog-accept"),
  pickerDialog: $("#picker-dialog"),
  pickerKicker: $("#picker-kicker"),
  pickerTitle: $("#picker-title"),
  pickerSummary: $("#picker-summary"),
  pickerDatePanel: $("#picker-date-panel"),
  pickerTimePanel: $("#picker-time-panel"),
  pickerChoicePanel: $("#picker-choice-panel"),
  calendarPrevious: $("#calendar-previous"),
  calendarNext: $("#calendar-next"),
  calendarMonth: $("#calendar-month"),
  calendarGrid: $("#calendar-grid"),
  timePickerPreview: $("#time-picker-preview"),
  hourStrip: $("#hour-strip"),
  minuteStrip: $("#minute-strip"),
  pickerChoiceList: $("#picker-choice-list"),
  pickerError: $("#picker-error"),
  pickerActions: $("#picker-actions"),
  pickerClear: $("#picker-clear"),
  pickerCancel: $("#picker-cancel"),
  pickerConfirm: $("#picker-confirm"),
  syncUpdateDialog: $("#sync-update-dialog"),
  syncUpdateTitle: $("#sync-update-title"),
  syncUpdatePills: $("#sync-update-pills"),
  syncUpdateBody: $("#sync-update-body"),
  syncUpdateDismiss: $("#sync-update-dismiss"),
  syncUpdateGoExams: $("#sync-update-go-exams"),
  syncUpdateGoGrades: $("#sync-update-go-grades"),
  toast: $("#toast"),
};


let pendingConfirmation = null;

export function showError(message, _title = "暂时无法读取") {
  state.error = String(message || "暂时无法读取");
  appActions.renderAccount?.();
}

export function clearError() {
  state.error = "";
  elements.mineError.textContent = "";
}


export function clampInteger(value, minimum, maximum, fallback) {
  const number = Number(value);
  if (!Number.isFinite(number)) return fallback;
  return Math.min(maximum, Math.max(minimum, Math.round(number)));
}


export function showLoading(message = "正在读取课表…") {
  updateSyncButton();
  elements.syncStatus.classList.add("syncing");
  state.error = "";
  appActions.renderAccount?.();
  if (state.view === "exams") elements.examState.textContent = message;
  else if (state.view === "grades") elements.gradeState.textContent = message;
  else elements.mineError.textContent = message;
}

export function finishLoading() {
  updateSyncButton();
  elements.syncStatus.classList.remove("syncing");
}

export function updateSyncButton() {
  const spinning = Boolean(state.syncing || state.examSyncing || state.gradeSyncing);
  elements.syncBtn.classList.toggle("is-spinning", spinning);
  elements.examRefresh.classList.toggle("is-spinning", state.examSyncing);
  elements.gradeRefresh.classList.toggle("is-spinning", state.gradeSyncing);
}

const themeMediaQuery = window.matchMedia("(prefers-color-scheme: dark)");

export function normalizeThemeMode(value) {
  return ["system", "light", "dark"].includes(value) ? value : "system";
}

export function resolveTheme(mode) {
  return mode === "system"
    ? themeMediaQuery.matches
      ? "dark"
      : "light"
    : mode;
}

export function renderThemeControl() {
  if (!elements.themeControl) return;
  for (const button of elements.themeControl.querySelectorAll("[data-theme-mode]")) {
    const selected = button.dataset.themeMode === state.themeMode;
    button.classList.toggle("is-selected", selected);
    button.setAttribute("aria-pressed", selected ? "true" : "false");
  }
  const modeLabel =
    state.themeMode === "system"
      ? "跟随系统"
      : state.themeMode === "dark"
        ? "深色"
        : "浅色";
  const resolvedLabel = state.resolvedTheme === "dark" ? "深色" : "浅色";
  elements.themeStatus.textContent = modeLabel;
  elements.themeDescription.textContent =
    state.themeMode === "system"
      ? `当前跟随 Android 系统，并使用${resolvedLabel}外观。`
      : `当前固定使用${modeLabel}外观。`;
}

export function applyThemeMode(mode, { persist = false } = {}) {
  state.themeMode = normalizeThemeMode(mode);
  state.resolvedTheme = resolveTheme(state.themeMode);
  const documentElement = document.documentElement;
  documentElement.dataset.theme = state.resolvedTheme;
  documentElement.dataset.themeMode = state.themeMode;
  documentElement.style.colorScheme = state.resolvedTheme;
  document
    .querySelector('meta[name="theme-color"]')
    ?.setAttribute(
      "content",
      state.resolvedTheme === "dark" ? "#101318" : "#f5f7fb",
    );
  if (persist) {
    try {
      localStorage.setItem(THEME_STORAGE_KEY, state.themeMode);
    } catch {}
  }
  try {
    window.GDUTSchedule?.setSystemTheme?.(state.resolvedTheme === "dark");
  } catch {}
  renderThemeControl();
}

export function initializeTheme() {
  applyThemeMode(document.documentElement.dataset.themeMode, {
    persist: false,
  });
  const handleSystemThemeChange = () => {
    if (state.themeMode === "system") {
      applyThemeMode("system", { persist: false });
    }
  };
  if (typeof themeMediaQuery.addEventListener === "function") {
    themeMediaQuery.addEventListener("change", handleSystemThemeChange);
  } else {
    themeMediaQuery.addListener(handleSystemThemeChange);
  }
  elements.themeControl?.addEventListener("click", (event) => {
    const button = event.target.closest("[data-theme-mode]");
    if (!button) return;
    applyThemeMode(button.dataset.themeMode, { persist: true });
  });
}


export function toast(message) {
  clearTimeout(toast.timer);
  clearTimeout(toast.hideTimer);
  elements.toast.textContent = message;
  elements.toast.classList.remove("hidden", "is-leaving");
  void elements.toast.offsetWidth;
  elements.toast.classList.add("is-visible");
  const reducedMotion = window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches;
  toast.timer = setTimeout(() => {
    elements.toast.classList.remove("is-visible");
    if (reducedMotion) {
      elements.toast.classList.add("hidden");
      return;
    }
    elements.toast.classList.add("is-leaving");
    toast.hideTimer = setTimeout(() => {
      elements.toast.classList.remove("is-leaving");
      elements.toast.classList.add("hidden");
    }, 160);
  }, 2600);
}

const dialogOpeners = new WeakMap();
const dialogCloseTimers = new WeakMap();
const dialogStageFrames = new WeakMap();
const dialogAnimations = new WeakMap();

function cancelDialogAnimation(dialog) {
  const active = dialogAnimations.get(dialog);
  if (active) {
    try {
      active.cancel();
    } catch {}
    dialogAnimations.delete(dialog);
  }
  dialog.classList.remove("is-waapi");
}

function cancelDialogStaging(dialog) {
  const pending = dialogStageFrames.get(dialog);
  if (pending) {
    cancelAnimationFrame(pending.outer);
    if (pending.inner) cancelAnimationFrame(pending.inner);
    dialogStageFrames.delete(dialog);
  }
  dialog.classList.remove("is-staging");
}

export function openDialog(dialog) {
  const pendingClose = dialogCloseTimers.get(dialog);
  if (pendingClose) {
    clearTimeout(pendingClose);
    dialogCloseTimers.delete(dialog);
  }
  cancelDialogStaging(dialog);
  cancelDialogAnimation(dialog);
  dialog.classList.remove("is-closing");
  if (document.activeElement instanceof HTMLElement && !dialog.contains(document.activeElement)) {
    dialogOpeners.set(dialog, document.activeElement);
  }
  const reducedMotion = window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches;
  const sheet = dialog.querySelector(".dialog");
  const useWaapi = !reducedMotion && typeof sheet?.animate === "function";
  if (!reducedMotion) {
    dialog.classList.add("is-staging");
    if (useWaapi) dialog.classList.add("is-waapi");
  }
  dialog.classList.remove("hidden");
  dialog.removeAttribute("aria-hidden");
  document.body.classList.add("dialog-open");
  if (!reducedMotion) {
    const token = { outer: 0, inner: 0 };
    token.outer = requestAnimationFrame(() => {
      token.inner = requestAnimationFrame(() => {
        dialogStageFrames.delete(dialog);
        if (useWaapi && sheet) {
          dialog.classList.remove("is-staging");
          const anim = sheet.animate(
            [
              { opacity: 0, transform: "translate3d(0, 48px, 0)" },
              { opacity: 1, transform: "translate3d(0, 0, 0)" },
            ],
            {
              duration: 280,
              easing: "cubic-bezier(0.05, 0.7, 0.1, 1)",
              fill: "none",
            },
          );
          dialogAnimations.set(dialog, anim);
          anim.onfinish = () => {
            if (dialogAnimations.get(dialog) === anim) {
              dialogAnimations.delete(dialog);
              dialog.classList.remove("is-waapi");
            }
          };
        } else {
          dialog.classList.remove("is-staging");
        }
      });
    });
    dialogStageFrames.set(dialog, token);
  }
  if (dialog === elements.importDialog) {
    window.setTimeout(() => {
      if (!dialog.classList.contains("hidden")) {
        elements.importTextarea.focus({ preventScroll: true });
      }
    }, reducedMotion ? 0 : 410);
  }
}

export function closeDialog(dialog) {
  if (
    !dialog ||
    dialog.classList.contains("hidden") ||
    dialog.classList.contains("is-closing")
  ) {
    return;
  }
  cancelDialogStaging(dialog);
  cancelDialogAnimation(dialog);
  const pendingClose = dialogCloseTimers.get(dialog);
  if (pendingClose) {
    clearTimeout(pendingClose);
    dialogCloseTimers.delete(dialog);
  }
  const finalizeClose = () => {
    dialogCloseTimers.delete(dialog);
    cancelDialogAnimation(dialog);
    dialog.classList.remove("is-closing", "is-stacked");
    dialog.classList.add("hidden");
    dialog.setAttribute("aria-hidden", "true");
    if (!document.querySelector(".dialog-backdrop:not(.hidden):not(.is-closing)")) {
      document.documentElement.classList.remove("dialog-open");
      document.body.classList.remove("dialog-open", "dialog-blur-bg");
    }
    const opener = dialogOpeners.get(dialog);
    dialogOpeners.delete(dialog);
    if (opener && opener.isConnected) {
      try {
        opener.focus({ preventScroll: true });
      } catch {}
    }
  };
  const reducedMotion = window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches;
  if (reducedMotion) {
    finalizeClose();
    return;
  }
  const sheet = dialog.querySelector(".dialog");
  const useWaapi = typeof sheet?.animate === "function";
  if (useWaapi) dialog.classList.add("is-waapi");
  dialog.classList.add("is-closing");
  if (
    !document.querySelector(
      ".dialog-backdrop:not(.hidden):not(.is-closing):not(.background-adjust-backdrop)",
    )
  ) {
    document.body.classList.remove("dialog-blur-bg");
  }
  let finished = false;
  const finishClose = (event) => {
    if (event && (event.target !== sheet || event.propertyName !== "transform")) {
      return;
    }
    if (finished) return;
    finished = true;
    sheet?.removeEventListener("transitionend", finishClose);
    finalizeClose();
  };
  if (useWaapi && sheet) {
    const anim = sheet.animate(
      [
        { opacity: 1, transform: "translate3d(0, 0, 0)" },
        { opacity: 0, transform: "translate3d(0, 28px, 0)" },
      ],
      {
        duration: 190,
        easing: "cubic-bezier(0.3, 0, 1, 1)",
        fill: "forwards",
      },
    );
    dialogAnimations.set(dialog, anim);
    anim.onfinish = () => finishClose();
  } else if (sheet) {
    sheet.addEventListener("transitionend", finishClose);
  }
  const timer = setTimeout(() => finishClose(), 240);
  dialogCloseTimers.set(dialog, timer);
}

export function requestConfirmation({
  kicker = "请确认操作",
  title,
  message,
  detailTitle = "",
  detailMeta = "",
  confirmLabel = "确认",
  cancelLabel = "取消",
}) {
  if (pendingConfirmation) settleConfirmation(false);
  elements.confirmKicker.textContent = kicker;
  elements.confirmTitle.textContent = title;
  elements.confirmMessage.textContent = message;
  elements.confirmDetailTitle.textContent = detailTitle;
  elements.confirmDetailMeta.textContent = detailMeta;
  elements.confirmDetail.classList.toggle(
    "hidden",
    !detailTitle && !detailMeta,
  );
  elements.confirmCancel.textContent = cancelLabel;
  elements.confirmAccept.textContent = confirmLabel;
  const stacked = [
    ...document.querySelectorAll(".dialog-backdrop:not(.hidden)"),
  ].some((dialog) => dialog !== elements.confirmDialog);

  return new Promise((resolve) => {
    pendingConfirmation = { resolve };
    elements.confirmDialog.classList.toggle("is-stacked", stacked);
    openDialog(elements.confirmDialog);
    window.setTimeout(() => {
      if (!elements.confirmDialog.classList.contains("hidden")) {
        elements.confirmTitle.focus({ preventScroll: true });
      }
    }, 350);
  });
}

export function settleConfirmation(confirmed) {
  const pending = pendingConfirmation;
  pendingConfirmation = null;
  closeDialog(elements.confirmDialog);
  elements.confirmDialog.classList.remove("is-stacked");
  pending?.resolve(confirmed);
}


export function formatDate(date) {
  return `${date.getMonth() + 1}月${date.getDate()}日`;
}

function parseLocalDateInput(value) {
  if (typeof value === "string") {
    const match = value.trim().match(/^(\d{4})-(\d{2})-(\d{2})$/);
    if (match) {
      return new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]));
    }
  }
  return new Date(value);
}

export function mondayForWeek(week) {
  if (!state.anchor) return null;
  const monday = parseLocalDateInput(state.anchor.monday);
  monday.setDate(monday.getDate() + (week - state.anchor.week) * 7);
  return monday;
}

export function mondayForDate(value) {
  const date = parseLocalDateInput(value);
  const weekday = date.getDay() || 7;
  return new Date(
    date.getFullYear(),
    date.getMonth(),
    date.getDate() - weekday + 1,
  );
}


export function safeStorageSet(key, value) {
  try {
    localStorage.setItem(key, value);
    return true;
  } catch {
    toast("本地存储空间不足，部分数据可能未保存");
    return false;
  }
}

