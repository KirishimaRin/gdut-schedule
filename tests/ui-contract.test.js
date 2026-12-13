import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const APP_SPLIT_FILES = [
  "app/src/app-core.js",
  "app/src/picker.js",
  "app/src/personalize.js",
  "app/src/custom-schedule.js",
  "app/src/exams-view.js",
  "app/src/grades-view.js",
  "app/src/tasks.js",
  "app/src/tasks-view.js",
  "app/src/app.js",
];

const readRaw = (path) => readFile(new URL(`../${path}`, import.meta.url), "utf8");
const read = async (path) => {
  if (path === "app/src/app.js") {
    const parts = await Promise.all(APP_SPLIT_FILES.map(readRaw));
    return parts.join("\n\n");
  }
  return readRaw(path);
};

test("desktop and Android board keep all seven days visible", async () => {
  const [app, html, styles] = await Promise.all([
    read("app/src/app.js"),
    read("app/index.html"),
    read("app/src/styles.css"),
  ]);

  assert.match(app, /data-course-index=/);
  assert.match(app, /showCourseDialog/);
  assert.match(html, /id="course-dialog"/);
  assert.match(html, /7 天同屏显示/);
  assert.doesNotMatch(html, /左右滑动/);
  assert.doesNotMatch(styles, /min-width:\s*700px/);
  assert.match(styles, /\.day-heads\s*\{[\s\S]*?repeat\(7,\s*minmax\(0,\s*1fr\)\)/);
  assert.match(styles, /\.day-columns\s*\{[\s\S]*?repeat\(7,\s*minmax\(0,\s*1fr\)\)/);
  assert.match(styles, /\.timetable-card\s*\{[\s\S]*?overflow:\s*hidden/);
  assert.match(app, /class="course-room"/);
  assert.match(app, /data-start-period=/);
  assert.match(app, /data-end-period=/);
  assert.match(app, /data-period-count=/);
  assert.doesNotMatch(app, /class="course-block[^"]*"[^>]*style="height:/);
  assert.match(app, /STORAGE_VERSION = 3/);
  assert.match(app, /stale manually selected week[\s\S]*?state\.selectedWeek = null/);
  assert.match(app, /state\.autoRefreshPending = false/);
  assert.doesNotMatch(app, /setTimeout\(refreshStaleSchedule/);
  assert.doesNotMatch(app, /setTimeout\(refreshExamRemindersOnLaunch/);
  assert.match(styles, /\.course-block span,[\s\S]*?white-space:\s*normal/);
  assert.match(styles, /\.course-block\[data-period-count="4"\]\s*\{[\s\S]*?height:\s*210px/);
});

test("timetable board switches weeks with a horizontal swipe", async () => {
  const [app, styles] = await Promise.all([
    read("app/src/app.js"),
    read("app/src/styles.css"),
  ]);

  assert.match(app, /timetableCard: \$\("\.timetable-card"\)/);
  assert.match(app, /addEventListener\("pointerdown", startWeekSwipe\)/);
  assert.match(app, /addEventListener\("pointerup", finishWeekSwipe\)/);
  assert.match(app, /addEventListener\("pointercancel"/);
  assert.match(app, /swipeWeekDelta\(\{ dx, dy, duration: Date\.now\(\) - start\.at \}\)/);
  assert.match(app, /playWeekSlide\(direction\)/);
  // Vertical scrolling must survive: touch-action stays pan-y.
  assert.match(styles, /\.timetable-card\s*\{[\s\S]*?touch-action:\s*pan-y/);
  assert.match(styles, /@keyframes week-slide-left/);
  assert.match(styles, /@keyframes week-slide-right/);
});

test("exam schedule uses the native POST bridge and a truthful empty state", async () => {
  const [app, exams, html, styles, main, bundler, manifest, pkg] = await Promise.all([
    read("app/src/app.js"),
    read("app/src/exams.js"),
    read("app/index.html"),
    read("app/src/styles.css"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("tools/bundle-web.js"),
    read("native-android/AndroidManifest.xml"),
    read("package.json"),
  ]);

  assert.match(html, /id="exams-view"/);
  assert.match(html, /data-view="exams"/);
  assert.match(html, /id="exam-refresh"/);
  assert.match(html, /id="exam-login"/);
  assert.match(html, /connect-src 'none'/);
  assert.match(styles, /\.dock\s*\{[\s\S]*?repeat\(5,\s*1fr\)/);
  assert.match(styles, /\.exam-card/);
  assert.match(app, /class="exam-detail-list"/);
  assert.match(app, /class="exam-detail-row"/);
  assert.match(app, /class="exam-more"/);
  assert.doesNotMatch(app, /class="exam-facts"/);

  assert.match(app, /EXAM_STORAGE_KEY = "gdut-exams-v1"/);
  assert.match(app, /window\.addEventListener\("gdut-exams", listener\)/);
  assert.match(app, /api\.fetchExams\(SEMESTER, requestId\)/);
  assert.match(app, /parseExamResponse\(text, new Date\(\)\)/);
  assert.match(app, /暂无考试安排/);
  assert.doesNotMatch(app, /maybeSyncExams/);
  assert.match(exams, /kcmc/);
  assert.match(exams, /ksrq/);
  assert.match(exams, /kssj/);
  assert.match(exams, /kscdmc/);
  assert.match(exams, /jkteaxms/);

  assert.match(main, /EXAM_API = BASE_URL \+ "\/xsksap!getDataList\.action"/);
  assert.match(main, /public void fetchExams\(String semester, String requestId\)/);
  assert.match(main, /requestPost\(\s*EXAM_API,[\s\S]*?"xnxqdm=" \+ semester/);
  assert.match(main, /setRequestMethod\(method\)/);
  assert.match(main, /application\/x-www-form-urlencoded; charset=UTF-8/);
  assert.match(main, /postEvent\("gdut-exams"/);

  assert.match(bundler, /readFile\(join\(appDir, "src", "exams\.js"\), "utf8"\)/);
  assert.match(bundler, /examsBundle/);
  assert.match(manifest, /android:versionCode="55"/);
  assert.match(manifest, /android:versionName="3\.0\.3\.1"/);
  assert.match(pkg, /"version": "3\.0\.3\.1"/);
});

test("exam cards stay compact until details open and sync onto the timetable", async () => {
  const [app, exams, styles, html] = await Promise.all([
    read("app/src/app.js"),
    read("app/src/exams.js"),
    read("app/src/native-google.css"),
    read("app/index.html"),
  ]);

  assert.match(exams, /export function examPeriodRange/);
  assert.match(app, /examPeriodRange\(exam, PERIOD_TIMES\)/);
  assert.match(app, /function examGridEntries/);
  assert.match(app, /function examBlockMarkup/);
  assert.match(app, /class="course-block exam-block/);
  assert.match(app, /data-exam-id=/);
  assert.match(app, /function openExamDetailsFromSchedule/);
  assert.match(app, /expandedExamIds:\s*new Set\(\)/);
  assert.match(app, /state\.expandedExamIds\.add\(examId\)/);
  assert.match(app, /classList\.add\("is-highlighted"\)/);
  assert.match(app, /function updateExamCardDetails/);
  assert.match(
    app,
    /updateExamCardDetails\(button\.closest\("\.exam-card"\), expanded\)/,
  );
  assert.match(app, /if \(pointerActivation\) button\.blur\(\)/);

  assert.match(app, /class="exam-card-statusline"/);
  assert.match(app, /class="exam-compact-facts"/);
  assert.match(app, /data-exam-action="toggle-details"/);
  assert.match(app, /aria-expanded="\$\{expanded \? "true" : "false"\}"/);
  assert.match(app, /class="exam-expanded-detail"/);
  assert.match(app, /class="exam-detail-list"/);
  assert.match(app, /groupMarkup\("待参加"/);
  assert.match(app, /class="exam-group is-ended exam-ended-details"/);

  assert.match(styles, /\.exam-group\.is-upcoming/);
  assert.match(styles, /\.exam-card\.ended\s*\{[\s\S]*?background:\s*#f1f3f4/);
  assert.match(styles, /\.exam-card\.is-custom\s*\{[\s\S]*?background:\s*#fffaf0/);
  assert.match(styles, /\.exam-compact-facts\s*\{/);
  assert.match(
    styles,
    /\.exam-compact-facts\s*\{[\s\S]*?font-size:\s*11px;[\s\S]*?font-weight:\s*600;/,
  );
  assert.match(styles, /\.exam-expand-button\s*\{/);
  assert.match(
    styles,
    /@media \(hover: hover\) and \(pointer: fine\)[\s\S]*?\.exam-expand-button:hover/,
  );
  assert.match(
    styles,
    /\.exam-expand-button:focus-visible\s*\{[\s\S]*?outline-offset:\s*-3px;[\s\S]*?background:\s*transparent/,
  );
  assert.match(
    styles,
    /\.exam-card\.is-expanded \.exam-expand-button\s*\{[\s\S]*?border-radius:\s*0/,
  );
  assert.match(styles, /\.exam-block\.custom-exam\s*\{/);
  assert.match(styles, /\.exam-block\.is-past\s*\{[\s\S]*?background:\s*#e1e3e6/);
  assert.match(styles, /\.exam-day-badge\s*\{/);
  assert.match(styles, /\.day-head\.has-exam\s*\{/);
  assert.match(styles, /@media \(max-width: 360px\)[\s\S]*?\.exam-compact-facts/);
  assert.match(html, /点课程或蓝色考试块可查看详情/);
});

test("overlapping timetable entries render as switchable stacked cards", async () => {
  const [app, styles, googleStyles] = await Promise.all([
    read("app/src/app.js"),
    read("app/src/styles.css"),
    read("app/src/native-google.css"),
  ]);

  assert.match(app, /function stackCardMeta/);
  assert.match(app, /function courseBlockMarkup/);
  assert.match(app, /function setTimetableStackFront/);
  assert.match(app, /function switchTimetableStack/);
  assert.match(app, /class="block-stack"/);
  assert.match(app, /data-stack-direction="cycle"/);
  assert.match(app, /aria-label="切换重叠卡片">↻</);
  assert.doesNotMatch(app, /data-stack-direction="up"/);
  assert.doesNotMatch(app, /data-stack-direction="down"/);
  assert.match(app, /stackMeta\.className/);
  assert.match(app, /aria-hidden="\$\{front \? "false" : "true"\}"/);
  assert.match(app, /frontCard\.dataset\.periodCount/);

  assert.match(styles, /\.block-stack\s*\{[\s\S]*?--stack-height/);
  assert.match(styles, /\.block-stack > \.course-block\s*\{/);
  assert.match(styles, /\.course-block\.is-stack-back\s*\{[\s\S]*?translateY/);
  assert.match(styles, /\.stack-controls\s*\{/);
  assert.match(styles, /\.stack-controls\s*\{[\s\S]*?left:\s*50%;[\s\S]*?transform:\s*translateX\(-50%\)/);
  assert.match(styles, /\.stack-kind-badge\s*\{/);
  assert.match(googleStyles, /\.block-stack/);
});

test("expanded exam details use compact responsive fact tiles", async () => {
  const styles = await read("app/src/native-google.css");
  assert.match(
    styles,
    /\.exam-detail-list\s*\{[\s\S]*?grid-template-columns:\s*repeat\(2,\s*minmax\(0,\s*1fr\)\)/,
  );
  assert.match(
    styles,
    /\.exam-detail-row\s*\{[\s\S]*?flex-direction:\s*column;[\s\S]*?border-radius:\s*12px/,
  );
  assert.match(
    styles,
    /\.exam-detail-row:nth-child\(3\)\s*\{[\s\S]*?grid-column:\s*1\s*\/\s*-1/,
  );
  assert.match(styles, /\.stack-controls\s*\{/);
});

test("grade transcript uses all-semester pagination and credit-weighted GPA", async () => {
  const [app, grades, html, styles, main, bundler] = await Promise.all([
    read("app/src/app.js"),
    read("app/src/grades.js"),
    read("app/index.html"),
    read("app/src/styles.css"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("tools/bundle-web.js"),
  ]);

  assert.match(html, /id="grades-view"/);
  assert.match(html, /data-view="grades"/);
  assert.match(html, /id="grade-refresh"/);
  assert.match(html, /id="grade-login"/);
  assert.match(html, /累计平均绩点/);
  assert.match(html, /课程绩点 × 学分加权/);
  assert.match(styles, /\.dock\s*\{[\s\S]*?repeat\(5,\s*1fr\)/);
  assert.match(styles, /\.grade-semester/);
  assert.match(styles, /\.grade-course/);
  assert.match(app, /<section class="grade-semester grade-semester-direct"/);
  assert.match(app, /grade-sort-seg/);
  assert.match(app, /data-grade-sort="desc"/);
  assert.match(app, /data-grade-sort="asc"/);
  assert.match(styles, /\.grade-term-header::-webkit-details-marker/);
  assert.match(styles, /\.grade-semester\[open\] \.grade-term-toggle/);

  assert.match(app, /GRADE_STORAGE_KEY = "gdut-grades-v1"/);
  assert.match(app, /window\.addEventListener\("gdut-grades", listener\)/);
  assert.match(app, /api\.fetchGrades\(requestId\)/);
  assert.match(app, /parseGradeResponse\(text\)/);
  assert.doesNotMatch(app, /maybeSyncGrades/);
  assert.match(app, /calculateWeightedGpa|summarizeGradeData/);

  assert.match(grades, /xskccjxx|xnxqdm/);
  assert.match(grades, /cjjd/);
  assert.match(grades, /zcj/);
  assert.match(grades, /xf/);
  assert.match(grades, /xnxqmc/);

  assert.match(main, /GRADE_API = BASE_URL \+ "\/xskccjxx!getDataList\.action"/);
  assert.match(main, /public void fetchGrades\(String requestId\)/);
  assert.match(main, /xnxqdm=&jhlxdm=&page=/);
  assert.match(main, /postEvent\("gdut-grades"/);

  assert.match(bundler, /readFile\(join\(appDir, "src", "grades\.js"\), "utf8"\)/);
  assert.match(bundler, /gradesBundle/);
});

test("custom courses and exams expose local-only create, delete and edit flows", async () => {
  const [app, schedule, exams, html, styles] = await Promise.all([
    read("app/src/app.js"),
    read("app/src/schedule.js"),
    read("app/src/exams.js"),
    read("app/index.html"),
    read("app/src/styles.css"),
  ]);

  assert.match(html, /id="custom-view"/);
  assert.match(html, /id="add-custom-course"/);
  assert.match(html, /id="custom-course-repeat"/);
  assert.match(html, /id="custom-course-end-date"/);
  assert.match(html, /id="delete-weeks-dialog"/);
  assert.match(html, /id="restore-school-dialog"/);
  assert.match(html, /id="exam-add"/);
  assert.match(html, /id="exam-dialog"/);

  assert.match(schedule, /export function expandCustomCourseRule/);
  assert.match(schedule, /export function findCustomCourseConflicts/);
  assert.match(schedule, /hiddenSchoolKeys = \[\]/);
  assert.match(schedule, /existing\.dateKey !== occurrence\.dateKey/);
  assert.match(schedule, /periodsOverlap/);
  assert.match(app, /state\.hiddenSchoolCourses/);
  assert.match(app, /findCustomCourseConflicts\([\s\S]*?state\.hiddenSchoolCourses/);
  assert.match(app, /excludedDates/);
  assert.match(app, /reconcileHiddenSchoolCourses/);
  assert.match(app, /openRestoreSchoolDialog/);
  assert.match(app, /normalizeCustomExams/);
  assert.match(app, /mergeExamLists/);
  assert.match(app, /editingExamId/);
  assert.match(exams, /export function normalizeCustomExams/);
  assert.match(exams, /export function mergeExamLists/);
  assert.match(styles, /\.custom-course-card/);
  assert.match(styles, /\.course-block\.custom-course/);
});

test("actions use the in-app confirmation sheet instead of browser dialogs", async () => {
  const [app, html, styles] = await Promise.all([
    read("app/src/app.js"),
    read("app/index.html"),
    read("app/src/styles.css"),
  ]);

  assert.match(html, /id="confirm-dialog"/);
  assert.match(html, /role="alertdialog"/);
  assert.match(html, /id="confirm-dialog-cancel"/);
  assert.match(html, /id="confirm-dialog-accept"/);
  assert.match(app, /function requestConfirmation/);
  assert.match(app, /function settleConfirmation/);
  assert.match(app, /event\.key === "Escape"/);
  assert.equal((app.match(/await requestConfirmation\(/g) || []).length, 5);
  assert.doesNotMatch(app, /window\.(confirm|alert|prompt)\s*\(/);
  assert.match(styles, /\.confirm-dialog\s*\{/);
  assert.match(styles, /\.confirm-dialog-detail\s*\{/);
  assert.match(styles, /\.confirm-dialog-actions\s*\{/);
});

test("date, time and period fields use app-native picker sheets", async () => {
  const [app, html, styles] = await Promise.all([
    read("app/src/app.js"),
    read("app/index.html"),
    read("app/src/styles.css"),
  ]);

  assert.match(html, /id="picker-dialog"/);
  assert.match(html, /id="calendar-grid"/);
  assert.match(html, /id="hour-strip"/);
  assert.match(html, /id="minute-strip"/);
  assert.match(html, /id="picker-choice-list"/);
  assert.match(html, /data-picker-kind="date"/);
  assert.match(html, /data-picker-kind="time"/);
  assert.match(html, /data-picker-options="periods"/);
  assert.match(html, /id="custom-course-form"[\s\S]*?novalidate/);
  assert.match(html, /id="exam-form"[\s\S]*?novalidate/);
  assert.doesNotMatch(html, /<input[^>]*type="(date|time|datetime-local|month|week)"/);
  assert.doesNotMatch(html, /<select\b/);

  assert.match(app, /function openPicker\(trigger\)/);
  assert.match(app, /function renderPickerCalendar\(\)/);
  assert.match(app, /function renderPickerTime\(\)/);
  assert.match(app, /function renderPickerChoices\(\)/);
  assert.match(app, /function setSegmentedValue\(input, value\)/);
  assert.match(app, /data-segmented-target/);
  assert.match(app, /pickerMinimumDate\(trigger\)/);
  assert.match(app, /input\.dispatchEvent\(new Event\("change"/);
  assert.match(app, /请完整填写课程名称、节次和课室/);

  assert.match(styles, /\.picker-trigger\s*\{/);
  assert.match(styles, /\.segmented-control\s*\{/);
  assert.match(styles, /\.calendar-grid\s*\{/);
  assert.match(styles, /\.time-choice-strip\s*\{/);
  assert.match(styles, /\.picker-choice-list\s*\{/);
});

test("focus notification keeps the confirmed island payload and one left icon", async () => {
  const [source, pillLayout, notificationIcon, manifest, receiver, scheduler, app, exams, html] = await Promise.all([
    read("native-android/src/edu/gdut/schedule/CourseFocusNotification.java"),
    read("native-android/res/layout/focus_status_bar.xml"),
    read("native-android/res/drawable/ic_notification.xml"),
    read("native-android/AndroidManifest.xml"),
    read("native-android/src/edu/gdut/schedule/CourseReminderReceiver.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
    read("app/src/app.js"),
    read("app/src/exams.js"),
    read("app/index.html"),
  ]);

  // v1.7 carried POST_PROMOTED_NOTIFICATIONS; without it Android 16 rejects
  // the promoted-ongoing flag and HyperOS never routes the notification to the
  // island. Dropping this permission is exactly what removed the island.
  assert.match(manifest, /android:versionCode="55"/);
  assert.match(manifest, /android:versionName="3\.0\.3\.1"/);
  assert.match(manifest, /android\.permission\.POST_PROMOTED_NOTIFICATIONS/);

  // The exact MIUI focus template that rendered on the device.
  assert.match(source, /"miui\.focus\.param"/);
  assert.match(source, /new JSONObject\(\)\.put\("param_v2", paramV2\)/);
  assert.match(source, /put\("protocol", 1\)/);
  assert.match(source, /put\("scene", "template_v2"\)/);
  assert.match(source, /put\("business", "course"\)/);
  assert.match(source, /put\("enableFloat", true\)/);
  assert.match(source, /put\("updatable", true\)/);
  assert.match(source, /put\("islandFirstFloat", true\)/);
  assert.match(source, /put\("filterWhenNoPermission", false\)/);
  assert.match(source, /put\("frontTitle", frontTitle\)/);
  assert.match(source, /"miui\.focus\.paramtextInfo"/);
  assert.match(source, /put\("islandProperty", 1\)/);
  assert.match(source, /put\("dismissIsland", false\)/);
  assert.match(source, /bigIslandArea/);
  assert.match(source, /imageTextInfoLeft/);
  assert.match(source, /smallIslandArea/);
  assert.match(source, /baseInfo/);
  assert.match(source, /miui\.focus\.pic_ticker/);
  assert.match(source, /miui\.focus\.pic_aod/);
  assert.match(source, /miui\.focus\.pic_imageText/);
  assert.match(source, /COLOR_COURSE_TITLE = "#0B57D0"/);
  assert.match(source, /COLOR_EXAM_TITLE = "#B06000"/);
  assert.match(source, /COLOR_TOMORROW_TITLE = "#174EA6"/);
  assert.match(source, /COLOR_CONTENT = "#444746"/);

  // Dedicated circular scene icons for the island; monochrome small icon stays untouched.
  assert.match(source, /R\.drawable\.ic_island_course/);
  assert.match(source, /R\.drawable\.ic_island_exam/);
  assert.match(source, /R\.drawable\.ic_island_tomorrow/);
  assert.match(receiver, /setSmallIcon\(R\.drawable\.ic_notification\)/);
  assert.match(notificationIcon, /M20,3h-1V1h-2v2H7V1H5v2H4/);
  assert.match(notificationIcon, /M7,10h4v4/);
  assert.doesNotMatch(source, /setLargeIcon/);
  assert.doesNotMatch(source, /R\.drawable\.ic_island\b/);

  // Promoted-ongoing is requested twice: on the builder extras and again on the
  // built notification, guarded by API 36, plus flag 262144.
  assert.match(source, /PROMOTED_ONGOING_EXTRA = "android\.requestPromotedOngoing"/);
  assert.match(source, /FLAG_PROMOTED_ONGOING = 262144/);
  assert.match(source, /extras\.putBoolean\(PROMOTED_ONGOING_EXTRA, true\)/);
  assert.match(source, /notification\.extras\.putBoolean\(PROMOTED_ONGOING_EXTRA, true\)/);
  assert.match(source, /setFlag\(FLAG_PROMOTED_ONGOING, true\)/);
  assert.match(source, /setOnlyAlertOnce\(true\)/);
  assert.match(source, /Build\.VERSION\.SDK_INT >= 36/);

  // v1.7 used BigTextStyle. ProgressStyle turns the post into an AOSP Live
  // Update and suppresses the HyperOS focus rendering, so it may only appear
  // in prose comments, never as a constructed style.
  assert.match(source, /new Notification\.BigTextStyle\(\)\.bigText\(styledDetail\)/);
  assert.doesNotMatch(source, /new Notification\.ProgressStyle/);
  assert.doesNotMatch(source, /setProgressSegments/);
  assert.doesNotMatch(source, /setStyle\([^)]*Progress/);
  assert.match(source, /RelativeSizeSpan\(1\.08f\)/);
  assert.match(source, /TypefaceSpan\("sans-serif-medium"\)/);

  // The collapsible pill is a custom RemoteViews: left course, right room/period + badge.
  assert.match(source, /STATUS_BAR_CONTENT_REMOTE = "miui\.focus\.rvBar"/);
  assert.match(source, /STATUS_BAR_CONTENT_REMOTE_NIGHT = "miui\.focus\.rvBarNight"/);
  assert.match(source, /new RemoteViews\(context\.getPackageName\(\), R\.layout\.focus_status_bar\)/);
  assert.match(source, /setTextViewText\(R\.id\.focus_status_course/);
  assert.match(source, /setTextViewText\(R\.id\.focus_status_meta/);
  assert.match(source, /setTextViewText\(R\.id\.focus_status_badge/);
  assert.match(source, /night \? Color\.WHITE : Color\.parseColor\("#1F1F1F"\)/);
  assert.match(source, /night \? Color\.parseColor\("#D1D5DB"\) : Color\.parseColor\("#444746"\)/);
  assert.match(pillLayout, /android:gravity="center_vertical"/);
  assert.match(pillLayout, /android:orientation="horizontal"/);
  assert.match(pillLayout, /android:paddingStart="7dp"/);
  assert.match(pillLayout, /android:paddingEnd="9dp"/);
  assert.match(pillLayout, /android:id="@\+id\/focus_status_course"[\s\S]*?textSize="11sp"/);
  assert.match(pillLayout, /android:id="@\+id\/focus_status_meta"[\s\S]*?textSize="10sp"/);
  assert.match(pillLayout, /android:id="@\+id\/focus_status_badge"[\s\S]*?textSize="9\.5sp"/);
  assert.match(pillLayout, /android:fontFamily="sans-serif-medium"/);

  // The status-bar chip must always show the course name. It used to fall back
  // to the time or “有课” once the name exceeded 7 characters, which is why the
  // same course sometimes showed its name and sometimes showed 有课.
  assert.match(source, /setShortCriticalText\(chipText\(course, timeLabel\)\)/);
  assert.match(source, /CHIP_MAX_CHARS = 7/);
  assert.match(source, /name\.substring\(0, CHIP_MAX_CHARS - 1\) \+ "…"/);

  // The countdown sits beside the course heading; refresh cadence stays one minute.
  assert.match(source, /long startAt = event\.optLong\("startAt", now \+ LEAD_MS\)/);
  assert.match(source, /countdownText\(startAt, now\)/);
  assert.match(source, /String displayTitle = joinNonEmpty\(heading, countdown\)/);
  assert.match(source, /setContentTitle\(displayTitle\)/);
  assert.doesNotMatch(source, /joinNonEmpty\(content, countdown\)/);
  assert.match(source, /还有 " \+ minutes \+ " 分钟/);
  assert.match(source, /考场  教2-527/);
  assert.match(source, /上午 1-2节 · 数字图像处理/);

  // No progress component at all: v2.4/v2.5 (bigIslandArea.progressTextInfo)
  // and v2.6 (top-level progressInfo) both rendered nothing on the device.
  assert.doesNotMatch(source, /progressInfo/);
  assert.doesNotMatch(source, /progressTextInfo/);
  assert.doesNotMatch(source, /colorProgress/);
  assert.doesNotMatch(source, /colorReach/);
  assert.doesNotMatch(source, /buildProgressInfo/);
  assert.doesNotMatch(source, /waitProgress/);

  // The summary-state island uses the A-zone image/text component only. The
  // B-zone picture repeated the same calendar on the right, so it is omitted.
  assert.match(source, /bigIslandArea\.put\("imageTextInfoLeft", imageTextLeft\)/);
  assert.doesNotMatch(source, /bigAreaPic/);
  assert.doesNotMatch(source, /bigIslandArea\.put\("picInfo"/);
  assert.match(source, /imageTextLeft\.put\("picInfo", picInfo\)/);
  assert.match(source, /LEAD_MS = 30L \* 60L \* 1000L/);
  assert.match(receiver, /NOTIFICATION_ID = 4301/);
  assert.match(receiver, /CHANNEL_ID = "course_focus"/);
  assert.match(scheduler, /UPDATE_INTERVAL_MS = 60L \* 1000L/);
  assert.match(source, /showTimedNotice/);
  assert.match(source, /buildTimedNoticeParams/);
  assert.match(source, /考·数字图像/);
  assert.match(source, /R\.drawable\.ic_notification_exam/);
  assert.match(source, /R\.drawable\.ic_notification_tomorrow/);
  assert.match(exams, /明日有考试安排/);
  assert.doesNotMatch(exams, /明日无考试安排/);
  assert.match(app, /buildExamReminderEvents/);
  assert.match(app, /buildDailyCourseReminderEvents/);
  assert.match(app, /focusExamTest/);
  assert.match(app, /focusCourseDayTest/);
  assert.match(html, /<details class="focus-diagnostics">/);
  assert.match(html, /<summary>[\s\S]*?开发者诊断与系统详情[\s\S]*?<\/summary>/);
  assert.match(html, /class="focus-status-list focus-status-primary"/);
  assert.match(
    html,
    /id="focus-island-feature"[\s\S]*?id="focus-permission"[\s\S]*?id="focus-next"/,
  );
  assert.match(scheduler, /MAX_EVENTS = 900/);
  assert.match(scheduler, /assignNotificationId/);

  // The new-style island fields that broke v2.0-2.1 must stay removed.
  assert.doesNotMatch(source, /put\("protocol", 3\)/);
  assert.doesNotMatch(source, /islandPriority/);
  assert.doesNotMatch(source, /islandTimeout/);
  assert.doesNotMatch(source, /imageTextInfoRight/);

  // Diagnostics tell the user whether SystemUI exposes the custom-view flag.
  assert.match(scheduler, /"canCustomFocus"/);
  assert.match(scheduler, /customFocusAllowed/);
  assert.match(scheduler, /put\("focusTemplate", focusTemplate\)/);
  assert.match(app, /customFocusAllowed/);
  assert.match(app, /"param_v2"/);
  assert.match(html, /id="focus-custom-permission"/);
  assert.match(html, /id="focus-template"/);
  // The lab must not advertise anything that does not actually render.
  assert.doesNotMatch(html, /进度条/);
  assert.doesNotMatch(app, /进度条/);

  assert.match(scheduler, /CourseReminderReceiver\.ACTION_UPDATE/);
  assert.match(scheduler, /UPDATE_INTERVAL_MS/);
  assert.match(scheduler, /scheduleNextUpdate/);
  assert.match(scheduler, /EXTRA_UPDATE_REQUEST_CODE/);

  // Overlay fallback stays banned by user request.
  assert.doesNotMatch(manifest, /SYSTEM_ALERT_WINDOW/);
});

test("vendor notification dispatcher keeps Xiaomi, OriginOS and public API 36 paths isolated", async () => {
  const [
    dispatcher,
    xiaomi,
    nativeLive,
    origin,
    receiver,
    scheduler,
    main,
    app,
  ] = await Promise.all([
    read("native-android/src/edu/gdut/schedule/FocusNotificationDispatcher.java"),
    read("native-android/src/edu/gdut/schedule/CourseFocusNotification.java"),
    read("native-android/src/edu/gdut/schedule/NativeLiveUpdateNotification.java"),
    read("native-android/src/edu/gdut/schedule/OriginOsNotification.java"),
    read("native-android/src/edu/gdut/schedule/CourseReminderReceiver.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("app/src/app.js"),
  ]);

  assert.match(dispatcher, /isXiaomi\(\)/);
  assert.match(dispatcher, /isOppoFamily\(\)/);
  assert.match(dispatcher, /isVivo\(\)/);
  assert.match(dispatcher, /CourseFocusNotification\.showCourse/);
  assert.match(dispatcher, /OriginOsNotification\.showCourse/);
  assert.match(dispatcher, /NativeLiveUpdateNotification\.showCourse/);
  assert.match(dispatcher, /TEMPLATE_ORIGINOS = "originos-superx"/);
  assert.match(dispatcher, /TEMPLATE_COLOROS = "coloros-live-update"/);
  assert.match(dispatcher, /static final class Api36/);
  assert.match(dispatcher, /canPostPromotedNotifications\(\)/);

  // Xiaomi must stay on the payload that renders on the user's phone.
  assert.match(xiaomi, /param_v2/);
  assert.doesNotMatch(xiaomi, /new Notification\.ProgressStyle/);
  assert.doesNotMatch(xiaomi, /setLargeIcon/);

  // Public promoted notification path is the ColorOS and generic fallback.
  assert.match(nativeLive, /FocusNotificationDispatcher\.Api36\.applyPromoted/);
  assert.match(dispatcher, /new Notification\.ProgressStyle\(\)/);
  assert.match(dispatcher, /setStyledByProgress\(false\)/);
  assert.match(dispatcher, /setShortCriticalText/);
  assert.match(dispatcher, /android\.requestPromotedOngoing/);
  assert.match(nativeLive, /Build\.VERSION\.SDK_INT >= 36/);
  assert.match(nativeLive, /Boolean\.TRUE\.equals\(promoted\)/);
  assert.doesNotMatch(nativeLive, /setLargeIcon/);

  // OriginOS uses ordinary notifications plus the official superx fields.
  assert.match(origin, /notification\.superx\.operation/);
  assert.match(origin, /notification\.superx\.showNotify/);
  assert.match(origin, /notification\.superx\.template/);
  assert.match(origin, /notification\.superx\.scene/);
  assert.match(origin, /notification\.superx\.baseInfos\.title/);
  assert.match(origin, /notification\.superx\.capsule\.state/);
  assert.match(origin, /notification\.superx\.infos\.coreInfo/);
  assert.match(origin, /notification\.superx\.shortInfos\.coreInfoShort/);
  assert.match(origin, /island\.superx\.leftTemplate/);
  assert.match(origin, /island\.superx\.rightTemplate/);
  assert.match(origin, /island\.superx\.rightInfo\.content/);
  assert.match(origin, /setSuperXInfosSceneList/);
  assert.doesNotMatch(origin, /Shizuku|su\s+-c|root shell/i);
  assert.doesNotMatch(origin, /setLargeIcon/);

  // Reminder receiver and scheduler tests all enter through the dispatcher.
  assert.match(receiver, /FocusNotificationDispatcher\.showCourse/);
  assert.match(receiver, /FocusNotificationDispatcher\.showTimedNotice/);
  assert.doesNotMatch(receiver, /CourseFocusNotification\.show/);
  assert.match(scheduler, /FocusNotificationDispatcher\.showTest/);
  assert.match(scheduler, /FocusNotificationDispatcher\.showExamTest/);
  assert.match(scheduler, /FocusNotificationDispatcher\.showCourseDayTest/);
  assert.match(main, /FocusScheduler\.showTest/);

  // The UI renders the native conclusion instead of promising a guaranteed pill.
  assert.match(scheduler, /原子通知由系统决定/);
  assert.match(scheduler, /不能保证一定显示/);
  assert.match(app, /status\.conclusionLabel/);
  assert.match(app, /OriginOS notification\.superx/);
  assert.match(app, /ColorOS 原生 Live Update/);
  assert.match(app, /普通高优先级通知/);
});

test("floating overlay fallback is removed", async () => {
  const [main, scheduler, manifest, html, app, styles] = await Promise.all([
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
    read("native-android/AndroidManifest.xml"),
    read("app/index.html"),
    read("app/src/app.js"),
    read("app/src/styles.css"),
  ]);

  assert.doesNotMatch(manifest, /SYSTEM_ALERT_WINDOW/);
  assert.doesNotMatch(main, /openOverlaySettings/);
  assert.doesNotMatch(scheduler, /overlayPermission/);
  assert.doesNotMatch(html, /focus-overlay/);
  assert.doesNotMatch(app, /focusOverlay/);
  assert.doesNotMatch(styles, /focus-overlay/);
});

test("background reminder setup is exposed to the web UI", async () => {
  const [main, scheduler, boot, manifest] = await Promise.all([
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
    read("native-android/src/edu/gdut/schedule/BootReceiver.java"),
    read("native-android/AndroidManifest.xml"),
  ]);

  assert.match(main, /openBackgroundSettings/);
  assert.match(main, /openExactAlarmSettings/);
  assert.match(main, /openBatterySettings/);
  assert.match(scheduler, /canScheduleExactAlarms/);
  assert.match(scheduler, /isIgnoringBatteryOptimizations/);
  assert.match(scheduler, /AutoStartManagementActivity/);
  assert.match(boot, /ACTION_TIME_CHANGED/);
  assert.match(boot, /ACTION_TIMEZONE_CHANGED/);
  assert.match(manifest, /android\.intent\.action\.TIME_SET/);
  assert.match(manifest, /android\.intent\.action\.TIMEZONE_CHANGED/);
});

test("v2.17 uses a dedicated background adjuster for gestures and draft persistence", async () => {
  const [html, app, styles, googleStyles, schedule, main, scheduler, manifest, pkg] =
    await Promise.all([
      read("app/index.html"),
      read("app/src/app.js"),
      read("app/src/styles.css"),
      read("app/src/native-google.css"),
      read("app/src/schedule.js"),
      read("native-android/src/edu/gdut/schedule/MainActivity.java"),
      read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
      read("native-android/AndroidManifest.xml"),
      read("package.json"),
    ]);

  assert.match(html, /id="personalize-view"/);
  assert.match(html, /data-view="personalize"/);
  assert.ok(
    html.indexOf('data-view="personalize"') >
      html.indexOf('data-view="mine"'),
  );
  assert.match(html, /id="choose-background"/);
  assert.match(html, /id="adjust-background"[^>]*disabled/);
  assert.match(html, /id="background-adjust-dialog"/);
  assert.match(html, /id="background-adjust-apply"/);
  assert.match(html, /id="background-adjust-cancel"/);
  assert.match(html, /id="background-adjust-reset"/);
  assert.match(html, /id="background-file-input"[^>]*accept="image\/\*,video\/\*"/);
  assert.match(html, /id="background-preview-timetable"/);
  assert.match(html, /id="background-preview-week-strip"/);
  assert.match(html, /id="ui-opacity"[^>]*min="0"[^>]*max="100"/);
  assert.match(html, /id="background-scale"[^>]*min="100"[^>]*max="250"/);
  assert.match(html, /id="course-lead-minutes"[^>]*min="0"[^>]*max="60"/);
  assert.match(html, /id="exam-lead-minutes"[^>]*min="0"[^>]*max="60"/);
  assert.match(
    html,
    /id="course-after-start-minutes"[^>]*min="0"[^>]*max="15"/,
  );
  assert.match(html, /id="daily-reminder-time"[^>]*value="18:00"/);
  assert.match(html, /id="daily-reminder-duration"[^>]*min="1"[^>]*max="30"/);
  assert.match(html, /img-src 'self' data: file: blob:/);
  assert.match(html, /media-src 'self' data: file: blob:/);
  const backgroundCardStart = html.indexOf(
    'class="settings-card background-settings-card"',
  );
  const backgroundCardEnd = html.indexOf("</section>", backgroundCardStart);
  assert.ok(backgroundCardStart >= 0 && backgroundCardEnd > backgroundCardStart);
  assert.doesNotMatch(
    html.slice(backgroundCardStart, backgroundCardEnd),
    /id="background-preview"/,
  );
  assert.ok(
    html.indexOf('id="background-preview"') >
      html.indexOf('id="background-adjust-dialog"'),
  );

  assert.match(app, /REMINDER_STORAGE_KEY = "gdut-reminder-settings-v1"/);
  assert.match(app, /BACKGROUND_STORAGE_KEY = "gdut-background-settings-v1"/);
  assert.match(
    app,
    /DEFAULT_REMINDER_SETTINGS[\s\S]*?leadMinutes: 30[\s\S]*?examLeadMinutes: 30[\s\S]*?afterStartMinutes: 5[\s\S]*?dailyReminderTime: "18:00"[\s\S]*?dailyDisplayMinutes: 10/,
  );
  assert.match(app, /DEFAULT_BACKGROUND_SETTINGS[\s\S]*?uiOpacity: 70/);
  assert.match(app, /personalize: 5/);
  assert.match(app, /function openBackgroundPicker/);
  assert.match(app, /function openBackgroundAdjustment/);
  assert.match(app, /function leaveBackgroundAdjustment/);
  assert.match(app, /backgroundAdjustSnapshot/);
  assert.match(app, /history\.pushState\(\{ backgroundAdjust: true \}/);
  assert.match(
    app,
    /leaveBackgroundAdjustment\(\{ save: false, fromHistory: true \}\)/,
  );
  assert.match(app, /leaveBackgroundAdjustment\(\{ save: true \}\)/);
  assert.match(
    app,
    /backgroundAdjust\.hidden = settings\.type !== "image"/,
  );
  assert.match(
    app,
    /event\.detail\.mediaType === "image"[\s\S]*?setTimeout\(openBackgroundAdjustment, 0\)/,
  );
  assert.match(
    app,
    /setBackgroundSettings\(\{\s*type: "image"[\s\S]*?setTimeout\(openBackgroundAdjustment, 0\)/,
  );
  assert.match(app, /api\.pickBackgroundMedia\(requestId\)/);
  assert.match(app, /window\.GDUTSchedule\?\.clearBackgroundMedia/);
  assert.match(app, /setCustomBackgroundActive/);
  assert.match(app, /leadMinutes: state\.reminderSettings\.leadMinutes/);
  assert.match(
    app,
    /buildExamReminderEvents\(state\.exams, now, \{\s*leadMinutes: state\.reminderSettings\.examLeadMinutes/,
  );
  assert.match(app, /afterStartMinutes: state\.reminderSettings\.afterStartMinutes/);
  assert.match(app, /reminderTime: state\.reminderSettings\.dailyReminderTime/);
  assert.match(
    app,
    /displayMinutes: state\.reminderSettings\.dailyDisplayMinutes/,
  );
  assert.match(app, /day-head\$\{day\.isToday \? " is-today"/);
  assert.match(app, /day-column\$\{dayInfo\.isToday \? " is-today"/);
  assert.match(app, /\$\{past \? " is-past" : ""\}/);
  assert.match(app, /refreshScheduleTemporalStyles/);
  assert.match(app, /function renderBackgroundPreview/);
  assert.match(app, /function applyGlassOpacity/);
  assert.match(app, /--glass-card-alpha/);
  assert.match(app, /--glass-control-alpha/);
  assert.match(app, /--glass-scrim-alpha/);
  assert.match(app, /--glass-blur-card/);
  assert.match(app, /is-fully-transparent-ui/);
  assert.match(app, /uiOpacity:\s*clampInteger\([\s\S]*?raw\?\.uiOpacity,[\s\S]*?0,[\s\S]*?100,/);
  assert.match(app, /clampInteger\(value, 0, 100, 70\)/);
  assert.match(app, /function syncBackgroundPreviewRatio/);
  assert.match(app, /window\.screen\?\.width/);
  assert.match(app, /window\.screen\?\.height/);
  assert.match(app, /--device-preview-aspect/);
  assert.match(app, /visualViewport\?\.addEventListener\("resize"/);
  assert.match(app, /function beginBackgroundPreviewGesture/);
  assert.match(app, /function updateBackgroundPreviewGesture/);
  assert.match(app, /function finishBackgroundPreviewGesture/);
  assert.match(app, /backgroundPreviewPointers/);
  assert.match(
    app,
    /pointerdown", \(event\) => \{\s*if \(\s*!state\.backgroundAdjusting/,
  );
  assert.match(app, /pointerdown/);
  assert.match(app, /pointermove/);
  assert.match(app, /setPointerCapture\(event\.pointerId\)/);
  assert.match(app, /offsetX: clampBackgroundOffset\(raw\?\.offsetX, scale\)/);
  assert.match(app, /offsetY: clampBackgroundOffset\(raw\?\.offsetY, scale\)/);
  assert.match(app, /--background-offset-x/);
  assert.match(app, /--background-offset-y/);
  assert.match(app, /--preview-background-x/);
  assert.match(app, /--preview-background-y/);
  assert.match(
    app,
    /const schedulePromise = fetchFromWebView\(\);\s*const examPromise = syncExams\(\{ silent: true \}\);/,
  );
  assert.match(app, /--preview-background-scale/);
  assert.match(app, /backgroundPreviewTimetable\.innerHTML/);
  assert.match(schedule, /options\?\.leadMinutes, 0, 60, 30/);
  assert.match(schedule, /options\?\.afterStartMinutes,[\s\S]*?0,[\s\S]*?15,/);
  assert.match(schedule, /options\?\.displayMinutes, 1, 30, 10/);
  assert.match(schedule, /reminderClock\(options\?\.reminderTime/);

  assert.match(styles, /\[hidden\]\s*\{\s*display:\s*none !important/);
  assert.match(
    styles,
    /\.app-background-media > img,[\s\S]*?translate3d\([\s\S]*?--background-offset-x[\s\S]*?--background-offset-y[\s\S]*?scale\(var\(--background-scale\)\)/,
  );
  assert.match(
    styles,
    /\.background-preview-stage > img,[\s\S]*?translate3d\([\s\S]*?--preview-background-x[\s\S]*?--preview-background-y[\s\S]*?scale\(var\(--preview-background-scale/,
  );
  assert.match(styles, /\.background-preview\s*\{[\s\S]*?cursor:\s*grab;[\s\S]*?touch-action:\s*none;/);
  assert.match(styles, /\.background-preview\.is-adjusting\s*\{\s*cursor:\s*grabbing;/);
  assert.match(styles, /\.background-preview\.is-adjusting[\s\S]*?transition:\s*none;/);
  assert.match(styles, /\.background-adjust-dialog\s*\{/);
  assert.match(styles, /#background-adjust-dialog \.background-preview\s*\{/);
  assert.match(
    styles,
    /#background-adjust-dialog \.background-preview-chip\s*\{\s*display:\s*none;/,
  );
  assert.match(styles, /\.background-adjust-actions\s*\{/);
  assert.match(
    styles,
    /\.background-adjust-actions\s*\{[\s\S]*?position:\s*sticky;[\s\S]*?bottom:\s*-20px;/,
  );
  assert.match(styles, /\.day-head\.is-today/);
  assert.match(styles, /\.day-column\.is-today/);
  assert.match(styles, /\.course-block\.is-past/);
  assert.match(
    googleStyles,
    /\.day-head\.is-today\s*\{[\s\S]*?background:\s*var\(--schedule-today-header\)/,
  );
  assert.match(
    googleStyles,
    /\.day-column\.is-today\s*\{[\s\S]*?box-shadow:[\s\S]*?schedule-today-outline/,
  );
  assert.match(
    googleStyles,
    /\.day-column\.is-today[\s\S]*?\.course-block:not\(\.is-past\)\s*\{[\s\S]*?background:\s*var\(--schedule-today-course\)/,
  );
  assert.match(
    googleStyles,
    /\.course-block\.is-past,[\s\S]*?opacity:\s*1;[\s\S]*?filter:\s*none;/,
  );
  assert.match(
    googleStyles,
    /--schedule-past-surface:\s*#3c4043;[\s\S]*?--schedule-past-ink:\s*#e8eaed;/,
  );
  assert.match(
    googleStyles,
    /body\[data-ui-variant="google-pure"\]\.has-custom-background[\s\S]*?\.week-chip:not\(\.active\)/,
  );
  assert.match(
    googleStyles,
    /\.has-custom-background[\s\S]*?background:\s*rgba\(248, 250, 253, var\(--glass-card-alpha\)\);[\s\S]*?blur\(var\(--glass-blur-card\)\)/,
  );
  assert.match(
    googleStyles,
    /\.has-custom-background[\s\S]*?:is\([\s\S]*?\.hero-schedule,[\s\S]*?\.grade-hero[\s\S]*?background:\s*rgba\(211, 227, 253, var\(--glass-hero-alpha\)\)/,
  );
  assert.match(
    googleStyles,
    /\.has-custom-background[\s\S]*?background:\s*rgba\(248, 250, 253, var\(--glass-rail-alpha\)\);/,
  );
  assert.match(
    googleStyles,
    /\.has-custom-background \.dock\s*\{[\s\S]*?background:\s*rgba\(248, 250, 253, var\(--glass-dock-alpha\)\)/,
  );
  assert.match(
    googleStyles,
    /\.has-custom-background[\s\S]*?\.dock-indicator\s*\{[\s\S]*?background:\s*rgba\(211, 227, 253,/,
  );
  assert.match(
    googleStyles,
    /body\.is-fully-transparent-ui \.dock\s*\{[\s\S]*?background:\s*transparent !important;[\s\S]*?backdrop-filter:\s*none !important;/,
  );
  assert.match(
    googleStyles,
    /body\.is-fully-transparent-ui \.dock-item,[\s\S]*?body\.is-fully-transparent-ui \.dock-item::before\s*\{[\s\S]*?background:\s*transparent !important;/,
  );
  assert.match(
    googleStyles,
    /\.has-custom-background[\s\S]*?\.range-setting,[\s\S]*?\.picker-trigger,[\s\S]*?background:\s*rgba\(248, 250, 253, var\(--glass-control-alpha\)\)/,
  );
  assert.match(
    googleStyles,
    /\.exam-detail-row,[\s\S]*?\.exam-extra span,[\s\S]*?\.grade-term-toggle,[\s\S]*?\.custom-course-facts span,[\s\S]*?\.picker-choice,/,
  );
  assert.match(
    googleStyles,
    /\.course-block:not\(\.is-past\):not\(\.custom-course\)[\s\S]*?var\(--glass-control-alpha\)/,
  );
  assert.match(
    googleStyles,
    /body\.is-fully-transparent-ui \.app-shell button,[\s\S]*?background:\s*transparent !important/,
  );
  assert.match(
    googleStyles,
    /html\[data-theme="dark"\] body\[data-ui-variant="google-pure"\]\.has-custom-background[\s\S]*?background:\s*rgba\(27, 30, 33, var\(--glass-card-alpha\)\)/,
  );
  assert.match(
    googleStyles,
    /html\[data-theme="dark"\] body\[data-ui-variant="google-pure"\]\.has-custom-background[\s\S]*?:is\(\.hero-schedule, \.grade-hero\)\s*\{[\s\S]*?background:\s*rgba\(8, 66, 160, var\(--glass-hero-alpha\)\)/,
  );
  assert.match(
    googleStyles,
    /html\[data-theme="dark"\] body\[data-ui-variant="google-pure"\]\.has-custom-background[\s\S]*?:is\(\.timetable-head, \.time-label, \.day-head, \.time-rail\)\s*\{[\s\S]*?background:\s*rgba\(19, 19, 20, var\(--glass-rail-alpha\)\)/,
  );
  assert.match(
    googleStyles,
    /html\[data-theme="dark"\] body\[data-ui-variant="google-pure"\]\.has-custom-background[\s\S]*?\.dock\s*\{[\s\S]*?background:\s*rgba\(31, 31, 31, var\(--glass-dock-alpha\)\)/,
  );
  assert.match(
    styles,
    /\.background-preview\s*\{[\s\S]*?aspect-ratio:\s*var\(--device-preview-aspect\)/,
  );
  assert.match(
    styles,
    /body\.is-fully-transparent-ui[\s\S]*?\.background-mini-app \*[\s\S]*?background:\s*transparent !important/,
  );
  assert.match(styles, /\.background-preview-phone\s*\{[\s\S]*?inset:\s*0;/);
  assert.doesNotMatch(
    styles,
    /\.background-preview-phone\s*\{[\s\S]*?aspect-ratio:/,
  );

  assert.match(main, /MAX_BACKGROUND_VIDEO_MS = 10_000L/);
  assert.match(main, /MAX_BACKGROUND_BYTES = 80L \* 1024L \* 1024L/);
  assert.match(main, /MediaMetadataRetriever/);
  assert.match(main, /METADATA_KEY_DURATION/);
  assert.match(main, /Intent\.ACTION_OPEN_DOCUMENT/);
  assert.match(main, /public void pickBackgroundMedia\(String requestId\)/);
  assert.match(main, /public void clearBackgroundMedia\(\)/);
  assert.match(main, /public void setCustomBackgroundActive\(boolean active\)/);
  assert.match(main, /deleteBackgroundFiles\(target\)/);
  assert.match(main, /executor = Executors\.newFixedThreadPool\(4\)/);
  assert.match(main, /parallelRequestExecutor = Executors\.newFixedThreadPool\([2-8]\)/);
  assert.match(main, /parallelRequestExecutor\.submit\([\s\S]*?request\(API_PREFIX \+ semester\)/);
  assert.match(main, /currentWeek\(semester\)[\s\S]*?TimeUnit\.SECONDS/);
  assert.match(scheduler, /endAt < startAt/);
  assert.match(scheduler, /A zero-minute "课后收起" setting is valid/);
  assert.match(
    scheduler,
    /long notifyAt = event\.optLong\("notifyAt", startAt - LEAD_MS\);[\s\S]*?long expireAt = event\.optLong\("expireAt", endAt\);[\s\S]*?setExact\(\s*alarms,\s*expireAt,\s*cancelIntent\(context, event, eventBase \+ 2\)\s*\)/,
  );
  assert.match(manifest, /android:versionCode="55"/);
  assert.match(manifest, /android:versionName="3\.0\.3\.1"/);
  assert.match(pkg, /"version": "3\.0\.3\.1"/);
});

test("startup defers hidden views and expensive scheduler work", async () => {
  const [app, main, scheduler] = await Promise.all([
    read("app/src/app.js"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
  ]);

  assert.match(app, /const FOCUS_SYNC_DELAY_MS = 300/);
  assert.match(app, /clearTimeout\(focusSyncTimer\)/);
  assert.doesNotMatch(
    app,
    /loadExamState\(\);\s*loadGradeState\(\);\s*render\(\);\s*renderExams\(\);\s*renderGrades\(\)/,
  );
  assert.match(app, /if \(isGrades\) \{\s*loadGradeState\(\);\s*renderGrades\(\)/);
  assert.match(app, /function renderExams\(\) \{\s*if \(state\.view !== "exams"\) return;/);
  assert.match(app, /function renderGrades\(\) \{\s*if \(state\.view !== "grades"\) return;/);
  assert.match(app, /runAfterFirstPaint/);
  assert.match(app, /requestIdleCallback/);
  assert.match(app, /hydrateStartupState/);
  assert.match(app, /examStateLoaded/);
  assert.match(app, /function ensurePeriodSelects/);
  assert.match(app, /rawSchoolCourses: serializeCourses/);
  assert.doesNotMatch(app, /schoolCourses: state\.schoolCourses/);
  assert.doesNotMatch(app, /populatePeriodSelects\(\);\s*loadState\(\)/);
  assert.doesNotMatch(
    app,
    /loadExamState\(\);\s*render\(\);\s*setView\("schedule"\)/,
  );

  assert.match(main, /schedulerExecutor = Executors\.newSingleThreadExecutor\(\)/);
  assert.match(main, /schedulerExecutor\.execute/);
  assert.match(main, /FocusScheduler\.restoreIfDue/);
  assert.match(main, /onPageFinished/);
  assert.match(
    main,
    /view\.postDelayed\(\s*MainActivity\.this::registerNotificationPermission/,
  );

  assert.match(scheduler, /REQUEST_SLOTS = "request_slots"/);
  assert.match(scheduler, /restoreIfDue/);
  assert.match(scheduler, /Math\.min\(previousSlots, MAX_EVENTS\)/);
});

test("native startup bundle merges the selected skin and micro-motion script", async () => {
  const [bundler, nativeHtml, nativeBundle] = await Promise.all([
    read("tools/bundle-web.js"),
    read("native-android/assets/public/index.html"),
    read("native-android/assets/public/src/bundle.js"),
  ]);

  assert.match(bundler, /const stylesheetAssets =/);
  assert.doesNotMatch(bundler, /material-(?:pure|hybrid)\.css/);
  assert.match(bundler, /motionScriptBlock/);
  assert.match(bundler, /motionScriptSource\.trim\(\)/);
  assert.equal(
    [...nativeHtml.matchAll(/<link rel="stylesheet" href="([^"]+)" \/>/g)]
      .length,
    1,
  );
  assert.match(nativeHtml, /href="\.\/src\/app\.css"/);
  assert.doesNotMatch(nativeHtml, /ui-tests\/material-motion\.js/);
  assert.match(nativeBundle, /md-motion-ready/);
});

test("theme mode persists and supports system, light and dark presentation", async () => {
  const [html, app, themeInit, css, main, nightStyles, nightColors] =
    await Promise.all([
      read("app/index.html"),
      read("app/src/app.js"),
      read("app/src/theme-init.js"),
      read("app/src/ui-tests/material-pure.css"),
      read("native-android/src/edu/gdut/schedule/MainActivity.java"),
      read("native-android/res/values-night/styles.xml"),
      read("native-android/res/values-night/colors.xml"),
    ]);

  assert.ok(
    html.indexOf('src="./src/theme-init.js"') <
      html.indexOf('href="./src/styles.css"'),
  );
  assert.match(html, /id="theme-control"/);
  assert.match(html, /data-theme-mode="system"/);
  assert.match(html, /data-theme-mode="light"/);
  assert.match(html, /data-theme-mode="dark"/);
  assert.match(themeInit, /gdut-theme-mode/);
  assert.match(themeInit, /prefers-color-scheme: dark/);
  assert.match(themeInit, /dataset\.themeMode = mode/);
  assert.match(app, /function applyThemeMode/);
  assert.match(app, /themeMediaQuery\.addEventListener\("change"/);
  assert.match(app, /GDUTSchedule\?\.setSystemTheme/);
  assert.match(css, /html\[data-theme="dark"\]/);
  assert.match(css, /--md-surface: #181a20/);
  assert.match(main, /public void setSystemTheme\(boolean dark\)/);
  assert.match(main, /APPEARANCE_LIGHT_STATUS_BARS/);
  assert.match(nightStyles, /android:windowLightStatusBar">false/);
  assert.match(nightStyles, /@color\/paper/);
  assert.match(nightColors, /#101318/);
});

test("P0 hardening: rolling alarm window, lifecycle guards, dynamic semester, and CSP-safe styles", async () => {
  const [app, html, main, login, scheduler, receiver] = await Promise.all([
    read("app/src/app.js"),
    read("app/index.html"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("native-android/src/edu/gdut/schedule/LoginActivity.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
    read("native-android/src/edu/gdut/schedule/CourseReminderReceiver.java"),
  ]);

  // CSP style-src 'self' file: forbids inline style="..." HTML attributes.
  assert.doesNotMatch(app, /\bstyle="/);
  assert.doesNotMatch(html, /\bstyle="/);
  assert.match(app, /node\.style\.gridRow = node\.dataset\.gridRow/);
  assert.match(app, /detectDefaultSemester/);
  assert.match(app, /api\.fetchTimetable\(SEMESTER, requestId\)/);

  // Rolling alarm window stays below Android's 500-alarm per-UID limit.
  assert.match(scheduler, /MAX_SCHEDULED_EVENTS = 120/);
  assert.match(scheduler, /ACTION_REPLENISH/);
  assert.match(scheduler, /PendingIntent\.FLAG_NO_CREATE/);
  assert.match(receiver, /ACTION_REPLENISH/);
  // Per-minute countdown updates must not re-alert sound/vibration.
  assert.match(receiver, /\.setOnlyAlertOnce\(true\)/);
  assert.doesNotMatch(receiver, /\.setOnlyAlertOnce\(false\)/);

  // MainActivity prevents post-destroy NPE and RejectedExecutionException.
  assert.match(main, /private volatile boolean destroyed/);
  assert.match(main, /submitTask\(ExecutorService target, Runnable task\)/);
  assert.match(main, /removeCallbacks\(resumeRestoreTask\)/);
  assert.match(main, /if \(destroyed \|\| webView == null \|\| !isTrustedPage\(\)\) return;/);

  // LoginActivity is semester-agnostic and allows authenticated empty timetables.
  assert.doesNotMatch(login, /xnxqdm=202601/);
  assert.match(login, /defaultAcademicSemester/);
  assert.match(login, /new JSONArray\(result\)/);
});

test("Material 3 LoginActivity theme sync, weekend auto-collapse, today focus bar, and modular app split", async () => {
  const [app, html, styles, googleStyles, login, main, bundler] = await Promise.all([
    read("app/src/app.js"),
    read("app/index.html"),
    read("app/src/styles.css"),
    read("app/src/native-google.css"),
    read("native-android/src/edu/gdut/schedule/LoginActivity.java"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("tools/bundle-web.js"),
  ]);

  // LoginActivity matches Material 3 light & dark palettes and receives theme from MainActivity.
  assert.match(main, /LoginActivity\.EXTRA_DARK_THEME/);
  assert.match(login, /EXTRA_DARK_THEME/);
  assert.match(login, /#F8FAFD/);
  assert.match(login, /#101318/);
  assert.match(login, /#0B57D0/);
  assert.match(login, /#A8C7FA/);
  assert.doesNotMatch(login, /#F4F0E7/);

  // Smart weekend auto-collapse + toggle + Today focus bar.
  assert.match(html, /id="weekend-toggle"/);
  assert.match(html, /id="today-banner"/);
  assert.match(styles, /\.timetable-grid\.is-weekdays-only \.day-heads/);
  assert.match(googleStyles, /\.today-focus-chip/);
  assert.match(app, /WEEKEND_STORAGE_KEY = "gdut-weekend-mode"/);
  assert.match(app, /function shouldCollapseWeekend/);
  assert.match(app, /function renderTodayBanner/);
  assert.match(app, /function buildTodayFocusItems/);

  // Modular split is wired in bundler.
  for (const mod of [
    "app-core.js",
    "picker.js",
    "personalize.js",
    "custom-schedule.js",
    "exams-view.js",
    "grades-view.js",
  ]) {
    assert.ok(bundler.includes(mod), `bundle-web.js must include ${mod}`);
  }
});

test("v3.0.1 audit hardening: bundler collision guard, API 36 back/insets, OriginOS silent, widget security", async () => {
  const [
    bundler,
    bundle,
    manifest,
    main,
    login,
    origin,
    receiver,
    scheduler,
    boot,
    widgetStore,
    tasksView,
  ] = await Promise.all([
    read("tools/bundle-web.js"),
    read("native-android/assets/public/src/bundle.js"),
    read("native-android/AndroidManifest.xml"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("native-android/src/edu/gdut/schedule/LoginActivity.java"),
    read("native-android/src/edu/gdut/schedule/OriginOsNotification.java"),
    read("native-android/src/edu/gdut/schedule/CourseReminderReceiver.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
    read("native-android/src/edu/gdut/schedule/BootReceiver.java"),
    read("native-android/src/edu/gdut/schedule/WidgetDataStore.java"),
    read("app/src/tasks-view.js"),
  ]);

  // Bundler enforces unique top-level symbols and parseClock is not clobbered in bundle.js.
  assert.match(bundler, /Top-level symbol collision in bundle/);
  assert.equal([...bundle.matchAll(/^function parseClock\(/gm)].length, 1);
  assert.equal([...bundle.matchAll(/^function cleanText\(/gm)].length, 1);
  assert.equal([...bundle.matchAll(/^function dateParts\(/gm)].length, 1);

  // tasks-view.js imports setPickerInputValue from picker.js (ESM-valid).
  assert.match(tasksView, /import \{ setPickerInputValue \} from "\.\/picker\.js"/);

  // Android 13-16 predictive back and Android 15-16 Edge-to-Edge IME insets.
  assert.match(main, /OnBackInvokedCallback/);
  assert.match(main, /WindowInsets\.Type\.ime\(\)/);
  assert.match(main, /view\.setPadding\(0, 0, 0, ime\.bottom\)/);
  assert.doesNotMatch(main, /WindowInsets\.CONSUMED/);
  assert.match(main, /clearSessionCookies/);
  assert.match(login, /OnBackInvokedCallback/);
  assert.match(login, /WindowInsets\.Type\.ime\(\)/);
  assert.match(login, /request\.isForMainFrame\(\)/);

  // Exported widgets must not accept spoofable WIDGET_COMPLETE_TASK broadcasts.
  assert.doesNotMatch(manifest, /WIDGET_COMPLETE_TASK/);
  assert.match(manifest, /SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED/);
  assert.match(boot, /ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED/);

  // OriginOS respects silent channel and attaches task actions.
  assert.match(origin, /CourseReminderReceiver\.baseBuilder\(context, silent\)/);
  assert.match(origin, /CourseReminderReceiver\.attachTaskActions/);

  // Dismissed notifications stay dismissed and swiped course alerts do not resurrect.
  assert.match(scheduler, /markEventDismissed/);
  assert.match(receiver, /isNotificationActive/);
  assert.match(widgetStore, /applyMidnightRollover/);
  assert.match(widgetStore, /clearPinnedTaskIfMatches/);

  // Staggered overlapping stack aligns front card to its true startPeriod,
  // state declares tasksLoaded, and compact/large widgets use distinct PendingIntent slots.
  const [app, appCore, compactWidget, largeWidget, widgetStyle] = await Promise.all([
    read("app/src/app.js"),
    read("app/src/app-core.js"),
    read("native-android/src/edu/gdut/schedule/ThreeModuleCompactWidgetProvider.java"),
    read("native-android/src/edu/gdut/schedule/ThreeModuleLargeWidgetProvider.java"),
    read("native-android/src/edu/gdut/schedule/WidgetStyleHelper.java"),
  ]);
  assert.match(app, /data-stack-start-period="/);
  assert.match(app, /stack\.style\.top = `\$\{Math\.max\(0, frontStart - stackStart\) \* 54 \+ 2\}px`/);
  assert.match(appCore, /tasksLoaded: false/);
  assert.match(compactWidget, /taskTemplatePendingIntent\(context, appWidgetId, 1\)/);
  assert.match(largeWidget, /taskTemplatePendingIntent\(\s*context,\s*appWidgetId,\s*2\s*\)/);
  assert.match(widgetStyle, /opacity <= 0[\s\S]*?Color\.TRANSPARENT/);
  assert.doesNotMatch(widgetStyle, /setBackgroundResource/);

  // Round 3 hardening: no hardcoded week-9 fallback, cross-semester tracking, complete local clear,
  // pretest bundling hook, and stable widget ListView IDs.
  const [pkg, widgetList] = await Promise.all([
    read("package.json"),
    read("native-android/src/edu/gdut/schedule/WidgetListService.java"),
  ]);
  assert.match(main, /estimateWeekForSemester/);
  assert.doesNotMatch(main, /week = 9;/);
  assert.doesNotMatch(main, /return 9;/);
  assert.doesNotMatch(app, /\|\| 9;/);
  assert.match(appCore, /semester: SEMESTER/);
  assert.match(app, /semesterChanged/);
  assert.match(app, /localStorage\.removeItem\(TASKS_STORAGE_KEY\)/);
  assert.match(app, /clearLocalNativeData/);
  assert.match(main, /public void clearLocalNativeData\(\)/);
  assert.match(widgetStore, /static void clearAll\(Context context\)/);
  assert.match(pkg, /"pretest": "node tools\/bundle-web\.js"/);
  assert.match(widgetList, /public boolean hasStableIds\(\)\s*\{\s*return true;/);

  // Round 4 hardening: first custom course fallback anchor, widget task countdown rollover,
  // stable widget ListView "due" field, dynamic UA version, and DST-safe fallbackCourseAnchor.
  const customSchedule = await read("app/src/custom-schedule.js");
  assert.match(customSchedule, /const anchor = state\.anchor \|\| appActions\.fallbackCourseAnchor\?\.\(\)/);
  assert.match(app, /dueDate: t\.dueDate/);
  assert.match(app, /dueAt: t\.dueAt/);
  assert.match(widgetStore, /refreshTaskCountdowns/);
  assert.match(widgetList, /item\.optString\("due", ""\)/);
  assert.doesNotMatch(widgetList, /"dueText"/);
  assert.doesNotMatch(login, /GDUTSchedule\/1\.6/);
  assert.match(login, /GDUTSchedule\/" \+ appVersion/);
  assert.match(main, /SESSION_EXPIRED_MESSAGE = "登录已过期，获取最新数据请重新登录"/);
  assert.match(main, /parseJsonObjectResponse/);
});

test("permission guide exposes 4 required background checks, OEM intents, Scheme B test panel, and post-sync sheet", async () => {
  const [app, html, styles, manifest, main, scheduler, dispatcher] = await Promise.all([
    read("app/src/app.js"),
    read("app/index.html"),
    read("app/src/native-google.css"),
    read("native-android/AndroidManifest.xml"),
    read("native-android/src/edu/gdut/schedule/MainActivity.java"),
    read("native-android/src/edu/gdut/schedule/FocusScheduler.java"),
    read("native-android/src/edu/gdut/schedule/FocusNotificationDispatcher.java"),
  ]);

  assert.match(manifest, /android\.permission\.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS/);
  assert.match(dispatcher, /brandFamily\(\)/);
  assert.match(scheduler, /openPromotedNotificationSettings/);
  assert.match(scheduler, /APP_NOTIFICATION_PROMOTION_SETTINGS/);
  assert.match(scheduler, /ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS/);
  assert.match(scheduler, /com\.coloros\.safecenter/);
  assert.match(scheduler, /com\.vivo\.permissionmanager/);
  assert.match(scheduler, /com\.hihonor\.systemmanager/);
  assert.match(main, /public boolean openPromotedNotificationSettings\(\)/);
  assert.match(main, /public boolean requestNotificationPermission\(\)/);
  assert.match(main, /onNativeFocusResume/);
  assert.match(main, /onRequestPermissionsResult/);

  assert.match(html, /id="mine-permission-banner"/);
  assert.match(html, /id="focus-bg-checklist"/);
  assert.match(html, /id="focus-island-checklist"/);
  assert.match(html, /id="focus-scene-control"/);
  assert.match(html, /id="permission-guide-dialog"/);
  assert.doesNotMatch(html, /id="focus-test-delay"/);
  assert.match(app, /PERMISSION_GUIDE_STORAGE_KEY = "gdut-permission-guide-v1"/);
  assert.match(app, /function resolveBrandGuide/);
  assert.match(app, /function buildPermissionChecklistModel/);
  assert.match(app, /function maybePromptFirstSyncPermissionGuide/);
  assert.match(app, /function setFocusTestScene/);
  assert.match(app, /window\.onNativeFocusResume =/);
  assert.match(styles, /\.permission-banner\s*\{/);
  assert.match(styles, /\.perm-checklist\s*\{/);
  assert.match(styles, /\.focus-test-panel\s*\{/);

  // Round 5 hardening: strict exactAlarmAllowed === true, WidgetListService getItemId lock,
  // MainActivity onNewIntent, non-clamped pre-semester anchor, cross-semester officialExams clear,
  // WidgetDataStore pendingCount exactness, exams connected check, and package-lock sync.
  const [widgetList, widgetStore, examsView, lockfile] = await Promise.all([
    read("native-android/src/edu/gdut/schedule/WidgetListService.java"),
    read("native-android/src/edu/gdut/schedule/WidgetDataStore.java"),
    read("app/src/exams-view.js"),
    read("package-lock.json"),
  ]);
  assert.match(app, /const exactAlarmOk = status\?\.exactAlarmAllowed === true;/);
  assert.match(app, /function clearStaleSemesterExams/);
  assert.match(app, /if \(!Number\.isFinite\(week\) \|\| week < 1\)/);
  assert.match(widgetList, /public long getItemId\(int position\)\s*\{\s*JSONObject item;\s*synchronized \(lock\)/);
  assert.match(main, /protected void onNewIntent\(Intent intent\)/);
  assert.match(widgetStore, /!tasksTruncated \|\| remaining\.length\(\) == 0/);
  assert.match(examsView, /state\.officialExams\.length > 0/);
  assert.match(lockfile, /"version": "3\.0\.3\.1"/);

  // Guard against requestId format drift between JS refreshFocusStatus and MainActivity regex.
  const requestIdRegexMatch = main.match(
    /public void requestFocusStatus\(String requestId\)\s*\{\s*if \(requestId == null \|\| !requestId\.matches\("([^"]+)"\)\)/,
  );
  assert.ok(requestIdRegexMatch, "MainActivity.requestFocusStatus must validate requestId");
  const javaRegex = new RegExp(`^${requestIdRegexMatch[1].replace(/\\\\/g, "\\")}$`);
  assert.match(app, /const requestId = `focus-\$\{Date\.now\(\)\}\$\{String\(focusRequestSeq\)\.padStart\(3, "0"\)\}`/);
  assert.match(`focus-${Date.now()}001`, javaRegex);

  // Midnight widget auto-refresh works offline across the whole semester without opening the app.
  const [receiver, boot, widgetJob, motionCss, motionJs] = await Promise.all([
    read("native-android/src/edu/gdut/schedule/CourseReminderReceiver.java"),
    read("native-android/src/edu/gdut/schedule/BootReceiver.java"),
    read("native-android/src/edu/gdut/schedule/WidgetRefreshJobService.java"),
    read("app/src/ui-tests/material-motion.css"),
    read("app/src/ui-tests/material-motion.js"),
  ]);
  assert.match(app, /coursesByDate:\s*compactCoursesByDate/);
  assert.match(app, /anchorDateKey/);
  assert.match(widgetStore, /optJSONObject\("coursesByDate"\)/);
  assert.match(widgetStore, /computeWeekLabel/);
  assert.match(widgetStore, /needsPeriodicRefresh/);
  assert.match(widgetList, /RemoteViews\.RemoteCollectionItems\.Builder/);
  assert.match(widgetJob, /class WidgetRefreshJobService extends JobService/);
  assert.match(manifest, /WidgetRefreshJobService/);
  assert.match(manifest, /BIND_JOB_SERVICE/);
  assert.match(scheduler, /scheduleNextMidnightWidgetRefresh/);
  assert.match(scheduler, /ACTION_WIDGET_SAFETY_REFRESH/);
  assert.match(scheduler, /WidgetRefreshJobService\.ensureScheduled/);
  assert.match(receiver, /ACTION_WIDGET_MIDNIGHT_REFRESH/);
  assert.match(receiver, /ACTION_WIDGET_SAFETY_REFRESH/);
  assert.match(boot, /ACTION_DATE_CHANGED/);
  assert.match(manifest, /android\.intent\.action\.DATE_CHANGED/);

  // Page-rise cleanup must settle with md-nav-settled so cards do not replay entrance animation.
  assert.match(motionCss, /\.md-nav-settled/);
  assert.match(motionJs, /panel\.classList\.add\("md-nav-settled"\)/);

  // Grades pagination avoids Oracle tie drift, and vivo Android 16 (OriginOS 6) uses Live Updates.
  assert.match(main, /\{\s*"cjdm",\s*"500"\s*\}/);
  assert.match(main, /\{\s*"xf",\s*"50"\s*\}/);
  assert.match(main, /parsed\.optJSONArray\("rows"\) == null/);
  assert.match(dispatcher, /TEMPLATE_ORIGINOS_LIVE = "originos-live-update"/);
  assert.match(
    dispatcher,
    /if \(isVivo\(\)\) \{\s*if \(Build\.VERSION\.SDK_INT >= 36 && Boolean\.TRUE\.equals\(canPostPromoted\(context\)\)\)/,
  );
  assert.match(scheduler, /vivo && Build\.VERSION\.SDK_INT < 36/);
  assert.match(app, /OriginOS 6 原生 Live Update/);

  // System calendar sync keeps personal events safe and upgrades ICS with VALARM.
  const calendarHelper = await read("native-android/src/edu/gdut/schedule/CalendarSyncHelper.java");
  assert.match(manifest, /android\.permission\.READ_CALENDAR/);
  assert.match(manifest, /android\.permission\.WRITE_CALENDAR/);
  assert.match(calendarHelper, /CalendarContract\.Events\.CONTENT_URI/);
  assert.match(calendarHelper, /CalendarContract\.Reminders\.CONTENT_URI/);
  assert.match(calendarHelper, /deleteTrackedEvents/);
  assert.match(calendarHelper, /synchronized \(SYNC_LOCK\)/);
  assert.match(calendarHelper, /OWNED_EVENT_SELECTION/);
  assert.match(calendarHelper, /ensureSyncSignature/);
  assert.match(calendarHelper, /buildEventFingerprint/);
  assert.match(calendarHelper, /eventExistsInCalendar/);
  assert.match(calendarHelper, /deleteSyncedTaskEvent/);
  assert.match(calendarHelper, /extractReminderMinutes/);
  assert.match(main, /CalendarSyncHelper\.clearSyncedEvents\(appContext\)/);
  assert.match(receiver, /CalendarSyncHelper\.deleteSyncedTaskEvent/);
  assert.match(main, /public void syncToSystemCalendar\(String payloadJson, String requestId\)/);
  assert.match(main, /public void syncToSystemCalendarAuto\(String payloadJson\)/);
  assert.match(main, /public void clearSystemCalendar\(String requestId\)/);
  assert.match(main, /public void requestCalendarSyncStatus\(String requestId\)/);
  assert.match(html, /id="calendar-sync-card"/);
  assert.match(html, /id="calendar-sync-tasks"/);
  assert.match(html, /id="focus-calendar-bridge"/);
  assert.match(html, /id="island-wizard-dialog"/);
  assert.match(html, /id="calendar-dedup-toggle"/);
  assert.match(app, /buildCalendarSyncEvents\(/);
  assert.match(app, /function scheduleAutoCalendarSync/);
  assert.match(app, /window\.addEventListener\("gdut-calendar-sync"/);
  assert.match(app, /function resolveIslandRecommendation/);
  assert.match(app, /function maybePromptIslandWizard/);
  assert.match(app, /function isCalendarPrimaryDedupActive/);
  assert.match(app, /DELIVERY_WIZARD_VERSION = 1/);
  assert.match(dispatcher, /isSamsung\(\)/);

  // Two new 4x4 home-screen widgets (Weekly Grid + Daily Overview) share full offline refresh & custom background.
  const [weekGridWidget, daily4x4Widget] = await Promise.all([
    read("native-android/src/edu/gdut/schedule/WeekGrid4x4WidgetProvider.java"),
    read("native-android/src/edu/gdut/schedule/DailyOverview4x4WidgetProvider.java"),
  ]);
  assert.match(manifest, /WeekGrid4x4WidgetProvider/);
  assert.match(manifest, /DailyOverview4x4WidgetProvider/);
  assert.match(widgetStore, /WeekGrid4x4WidgetProvider\.class/);
  assert.match(widgetStore, /DailyOverview4x4WidgetProvider\.class/);
  assert.match(weekGridWidget, /WidgetStyleHelper\.applyWidgetBackground/);
  assert.match(weekGridWidget, /scheduleNextMidnightWidgetRefresh/);
  assert.match(daily4x4Widget, /WidgetStyleHelper\.applyWidgetBackground/);
  assert.match(daily4x4Widget, /scheduleNextMidnightWidgetRefresh/);
  assert.match(widgetList, /SECTION_DAILY_TODAY/);
  assert.match(widgetList, /widget_item_daily_4x4/);
});
