import test from "node:test";
import assert from "node:assert/strict";
import {
  buildCalendarSyncEvents,
  buildCourseEvents,
  buildDailyCourseReminderEvents,
  buildVisibleCourseOccurrences,
  coursesForWeek,
  detectCurrentWeek,
  expandCustomCourseRule,
  findCustomCourseConflicts,
  mergeSemesterWithWeek,
  normalizeCourses,
  parseApiResponse,
  parsePeriods,
  PERIOD_TIMES,
  repairJson,
  swipeWeekDelta,
  toIcs,
} from "../app/src/schedule.js";

const course = (overrides = {}) => ({
  dgksdm: "3409770",
  kcmc: "数字图像处理",
  teaxms: "何家峰",
  xq: "1",
  jcdm2: "01,02",
  zc: "9",
  jxcdmc: "教2-527",
  jxbmc: "信息工程24(1)",
  jxhjmc: "理论教学",
  sknrjj: "3-3 直方图处理",
  ...overrides,
});

test("repairs unescaped quotes in API text", () => {
  const raw = '[[{"name":"坚持"一国两制"方针"}],[]]';
  assert.equal(repairJson(raw), '[[{"name":"坚持\\"一国两制\\"方针"}],[]]');
  assert.deepEqual(parseApiResponse(raw), [[{ name: '坚持"一国两制"方针' }], []]);
});

test("normalizes period ranges and weekdays", () => {
  const [result] = normalizeCourses([course()]);
  assert.equal(result.name, "数字图像处理");
  assert.deepEqual(result.periods, [1, 2]);
  assert.equal(result.startPeriod, 1);
  assert.equal(result.endPeriod, 2);
  assert.equal(result.weekday, 1);
});

test("parses every period format used by the school API", () => {
  assert.deepEqual(parsePeriods("01,02"), [1, 2]);
  assert.deepEqual(parsePeriods(undefined, "1-4"), [1, 2, 3, 4]);
  assert.deepEqual(parsePeriods("01020304"), [1, 2, 3, 4]);
  assert.deepEqual(parsePeriods("1，2；3至4"), [1, 2, 3, 4]);
});

test("unions jcdm2 and jcdm without dropping either field", () => {
  const [result] = normalizeCourses([
    course({ jcdm2: "01,02", jcdm: "03,04" }),
  ]);
  assert.deepEqual(result.periods, [1, 2, 3, 4]);
  assert.equal(result.startPeriod, 1);
  assert.equal(result.endPeriod, 4);
});

test("merges touching periods for the same course", () => {
  const records = normalizeCourses([
    course({ dgksdm: "first", jcdm2: "01,02", sknrjj: "第一部分" }),
    course({ dgksdm: "second", jcdm2: "03,04", sknrjj: "第二部分" }),
  ]);
  assert.equal(records.length, 1);
  assert.deepEqual(records[0].periods, [1, 2, 3, 4]);
  assert.match(records[0].content, /第一部分/);
  assert.match(records[0].content, /第二部分/);
});

test("merges touching records even when non-display metadata differs", () => {
  const records = normalizeCourses([
    course({
      dgksdm: "first",
      jcdm2: "01",
      jxbmc: "信息工程24(1)",
      jxhjmc: "理论教学",
    }),
    course({
      dgksdm: "second",
      jcdm2: "02",
      jxbmc: "信息工程24(1),信息工程24(2)",
      jxhjmc: "实验教学",
    }),
  ]);
  assert.equal(records.length, 1);
  assert.deepEqual(records[0].periods, [1, 2]);
  assert.equal(records[0].startPeriod, 1);
  assert.equal(records[0].endPeriod, 2);
});

test("does not merge adjacent courses from different rooms", () => {
  const records = normalizeCourses([
    course({ dgksdm: "first", jcdm2: "01,02", jxcdmc: "教2-527" }),
    course({ dgksdm: "second", jcdm2: "03,04", jxcdmc: "工学楼" }),
  ]);
  assert.equal(records.length, 2);
  assert.deepEqual(records.map((item) => item.periods), [[1, 2], [3, 4]]);
});

test("filters the selected week", () => {
  const records = normalizeCourses([course(), course({ zc: "10", kcmc: "机器学习" })]);
  assert.deepEqual(
    coursesForWeek(records, 9).map((item) => item.name),
    ["数字图像处理"],
  );
});

test("detects week from Monday of the current week", () => {
  const records = normalizeCourses(Array.from({ length: 19 }, (_, index) => course({ zc: String(index + 1) })));
  const anchor = { week: 9, monday: new Date(2026, 9, 26) };
  assert.equal(detectCurrentWeek(records, new Date(2026, 9, 27), anchor), 9);
  assert.equal(detectCurrentWeek(records, new Date(2026, 10, 3), anchor), 10);
});

test("merges full-semester courses with current-week calendar", () => {
  const full = '[[{"dgksdm":"3409770","kcmc":"数字图像处理","xq":"1","jcdm2":"01,02","zc":"9"}],[]]';
  const week =
    '[[{"dgksdm":"3409770","kcmc":"数字图像处理","xq":"1","jcdm2":"01,02","zc":"9"}],[{"xqmc":"1","rq":"2026-10-26"}]]';
  const merged = mergeSemesterWithWeek(full, week);
  assert.equal(merged.records.length, 1);
  assert.equal(merged.week, 9);
  assert.equal(merged.calendarRows[0].rq, "2026-10-26");
});

test("handles a week without scheduled courses but with calendar rows", () => {
  const full = '[[{"dgksdm":"3409770","kcmc":"数字图像处理","xq":"1","jcdm2":"01,02","zc":"9"}],[]]';
  const week = '[[],[{"xqmc":"1","rq":"2026-10-26"}]]';
  const merged = mergeSemesterWithWeek(full, week);
  assert.equal(merged.week, 0);
  assert.equal(merged.calendarRows.length, 1);
});

test("builds grouped absolute focus events and skips past classes", () => {
  const courses = normalizeCourses([
    course({ dgksdm: "a", zc: "9", xq: "1", jcdm2: "01,02", kcmc: "数字图像处理", jxcdmc: "教2-527" }),
    course({ dgksdm: "b", zc: "9", xq: "1", jcdm2: "01,02", kcmc: "机器学习", jxcdmc: "教1-201" }),
    course({ dgksdm: "c", zc: "9", xq: "1", jcdm2: "03,04", kcmc: "通信原理", jxcdmc: "教3-101" }),
    course({ dgksdm: "d", zc: "8", xq: "1", jcdm2: "01,02", kcmc: "旧课" }),
  ]);
  const events = buildCourseEvents(
    courses,
    { week: 9, monday: new Date(2026, 9, 26) },
    new Date(2026, 9, 26, 8, 0),
  );
  assert.equal(events.length, 2);
  assert.equal(events[0].startAt, new Date(2026, 9, 26, 8, 30).getTime());
  assert.equal(events[0].endAt, new Date(2026, 9, 26, 8, 35).getTime());
  assert.equal(events[0].notifyAt, new Date(2026, 9, 26, 8, 0).getTime());
  assert.match(events[0].content, /数字图像处理/);
  assert.match(events[0].content, /机器学习/);
  assert.match(events[0].content, /08:30-10:05/);
  assert.equal(events[0].periodLabel, "第1-2节");
});

test("uses the official GDUT timetable for every period", () => {
  assert.deepEqual(
    PERIOD_TIMES.map(({ period, start, end }) => [period, start, end]),
    [
      [1, "08:30", "09:15"],
      [2, "09:20", "10:05"],
      [3, "10:25", "11:10"],
      [4, "11:15", "12:00"],
      [5, "13:50", "14:35"],
      [6, "14:40", "15:25"],
      [7, "15:30", "16:15"],
      [8, "16:30", "17:15"],
      [9, "17:20", "18:05"],
      [10, "18:30", "19:15"],
      [11, "19:20", "20:05"],
      [12, "20:10", "20:55"],
    ],
  );
});

test("schedules a sixth-period reminder thirty minutes before 14:40", () => {
  const courses = normalizeCourses([
    course({ dgksdm: "sixth", zc: "9", xq: "1", jcdm2: "06", kcmc: "通信原理" }),
  ]);
  const [event] = buildCourseEvents(
    courses,
    { week: 9, monday: new Date(2026, 9, 26) },
    new Date(2026, 9, 26, 12, 0),
  );
  assert.equal(event.startAt, new Date(2026, 9, 26, 14, 40).getTime());
  assert.equal(event.notifyAt, new Date(2026, 9, 26, 14, 10).getTime());
  assert.match(event.content, /14:40-15:25/);
});

test("applies a custom lead time and immediate post-start expiry", () => {
  const courses = normalizeCourses([
    course({ dgksdm: "custom-timing", zc: "9", xq: "1", jcdm2: "06" }),
  ]);
  const [event] = buildCourseEvents(
    courses,
    { week: 9, monday: new Date(2026, 9, 26) },
    new Date(2026, 9, 26, 12, 0),
    { leadMinutes: 60, afterStartMinutes: 0 },
  );

  assert.equal(event.startAt, new Date(2026, 9, 26, 14, 40).getTime());
  assert.equal(event.notifyAt, new Date(2026, 9, 26, 13, 40).getTime());
  assert.equal(event.endAt, event.startAt);
});

test("builds 18:00 reminders for tomorrow's course names and empty days", () => {
  const courses = normalizeCourses([
    course({
      dgksdm: "monday",
      zc: "9",
      xq: "1",
      jcdm2: "01,02",
      kcmc: "数字图像处理",
      jxcdmc: "教2-527",
    }),
    course({
      dgksdm: "tuesday",
      zc: "9",
      xq: "2",
      jcdm2: "03,04",
      kcmc: "机器学习",
      jxcdmc: "教1-201",
    }),
  ]);
  const events = buildDailyCourseReminderEvents(
    courses,
    { week: 9, monday: new Date(2026, 9, 26) },
    new Date(2026, 9, 26, 12, 0),
    2,
  );

  assert.equal(events.length, 2);
  assert.equal(events[0].notifyAt, new Date(2026, 9, 26, 18, 0).getTime());
  assert.equal(events[0].expireAt - events[0].notifyAt, 10 * 60 * 1000);
  assert.equal(events[0].chipLeft, "明日 1 门课");
  assert.equal(events[0].chipRight, "首节 3-4节");
  assert.equal(events[0].chipBadge, "10:25");
  assert.equal(events[0].content, "上午 3-4节 · 机器学习");
  assert.doesNotMatch(events[0].content, /教1-201|10:25|11:10/);

  assert.equal(events[1].notifyAt, new Date(2026, 9, 27, 18, 0).getTime());
  assert.equal(events[1].chipLeft, "明日无课程");
  assert.equal(events[1].chipRight, "");
  assert.equal(events[1].content, "明日无课程");
});

test("uses the configured daily reminder time and display duration", () => {
  const courses = normalizeCourses([
    course({
      dgksdm: "configured-daily",
      zc: "9",
      xq: "2",
      jcdm2: "01,02",
      kcmc: "工程实践",
    }),
  ]);
  const [event] = buildDailyCourseReminderEvents(
    courses,
    { week: 9, monday: new Date(2026, 9, 26) },
    new Date(2026, 9, 26, 16, 0),
    1,
    { reminderTime: "19:15", displayMinutes: 30 },
  );

  assert.equal(event.notifyAt, new Date(2026, 9, 26, 19, 15).getTime());
  assert.equal(event.expireAt - event.notifyAt, 30 * 60 * 1000);
  assert.match(event.content, /工程实践/);
});

test("expands a one-off custom course on its exact date", () => {
  const [occurrence] = expandCustomCourseRule(
    {
      id: "makeup",
      name: "调课 · 数字图像处理",
      room: "教2-527",
      startDate: "2026-11-02",
      endDate: "2026-11-02",
      repeat: false,
      startPeriod: 3,
      endPeriod: 4,
      excludedDates: [],
    },
    { week: 9, monday: new Date(2026, 9, 26) },
  );
  assert.equal(occurrence.dateKey, "2026-11-02");
  assert.equal(occurrence.week, 10);
  assert.equal(occurrence.weekday, 1);
  assert.deepEqual(occurrence.periods, [3, 4]);
  assert.equal(occurrence.source, "custom");
});

test("expands weekly custom courses and honours excluded weeks", () => {
  const occurrences = expandCustomCourseRule(
    {
      id: "weekly",
      name: "每周调课",
      room: "教1-201",
      startDate: "2026-11-03",
      endDate: "2026-11-17",
      repeat: true,
      startPeriod: 5,
      endPeriod: 6,
      excludedDates: ["2026-11-10"],
    },
    { week: 9, monday: new Date(2026, 9, 26) },
  );
  assert.deepEqual(
    occurrences.map((item) => item.dateKey),
    ["2026-11-03", "2026-11-17"],
  );
});

test("hidden school occurrences disappear while custom courses remain", () => {
  const school = normalizeCourses([
    course({
      dgksdm: "hidden-school",
      zc: "10",
      xq: "1",
      jcdm2: "01,02",
      kcmc: "学校课程",
    }),
  ]);
  const anchor = { week: 9, monday: new Date(2026, 9, 26) };
  const key = buildVisibleCourseOccurrences(school, [], [], anchor)[0]
    .schoolOccurrenceKey;
  const visible = buildVisibleCourseOccurrences(
    school,
    [
      {
        id: "custom",
        name: "自定义课程",
        room: "教3-101",
        startDate: "2026-11-02",
        endDate: "2026-11-02",
        repeat: false,
        startPeriod: 3,
        endPeriod: 4,
        excludedDates: [],
      },
    ],
    [{ key }],
    anchor,
  );
  assert.deepEqual(visible.map((item) => item.name), ["自定义课程"]);
});

test("conflict checks ignore school occurrences the user already removed", () => {
  const school = normalizeCourses([
    course({
      dgksdm: "conflict-school",
      zc: "10",
      xq: "1",
      jcdm2: "01,02",
      kcmc: "学校课程",
    }),
  ]);
  const anchor = { week: 9, monday: new Date(2026, 9, 26) };
  const hiddenKey = buildVisibleCourseOccurrences(school, [], [], anchor)[0]
    .schoolOccurrenceKey;
  const rule = {
    id: "replacement",
    name: "替代课程",
    room: "教2-527",
    startDate: "2026-11-02",
    endDate: "2026-11-02",
    repeat: false,
    startPeriod: 1,
    endPeriod: 2,
    excludedDates: [],
  };

  assert.equal(findCustomCourseConflicts(rule, school, [], anchor).length, 1);
  assert.deepEqual(
    findCustomCourseConflicts(rule, school, [], anchor, [{ key: hiddenKey }]),
    [],
  );
});

test("conflict checks include both school and existing custom courses", () => {
  const school = normalizeCourses([
    course({
      dgksdm: "school-conflict",
      zc: "10",
      xq: "1",
      jcdm2: "01,02",
      kcmc: "学校课程",
    }),
  ]);
  const anchor = { week: 9, monday: new Date(2026, 9, 26) };
  const existing = {
    id: "existing",
    name: "已有自定义",
    room: "教1-201",
    startDate: "2026-11-02",
    endDate: "2026-11-02",
    repeat: false,
    startPeriod: 3,
    endPeriod: 4,
    excludedDates: [],
  };
  const conflicts = findCustomCourseConflicts(
    {
      ...existing,
      id: "candidate",
      name: "待添加课程",
      startPeriod: 2,
      endPeriod: 3,
    },
    school,
    [existing],
    anchor,
  );
  assert.deepEqual(
    conflicts.map((item) => [item.source, item.course]),
    [
      ["school", "学校课程"],
      ["custom", "已有自定义"],
    ],
  );
});

test("Friday 18:00 combines Saturday and Sunday and skips empty weekends", () => {
  const anchor = { week: 9, monday: new Date(2026, 9, 26) };
  const weekendCourses = normalizeCourses([
    course({
      dgksdm: "sat",
      zc: "9",
      xq: "6",
      jcdm2: "01,02",
      kcmc: "周六课程",
    }),
    course({
      dgksdm: "sun",
      zc: "9",
      xq: "7",
      jcdm2: "05,06",
      kcmc: "周日课程",
    }),
  ]);
  const [weekend] = buildDailyCourseReminderEvents(
    weekendCourses,
    anchor,
    new Date(2026, 9, 30, 12),
    1,
  );
  assert.equal(weekend.chipLeft, "周末 2 门课");
  assert.equal(weekend.chipRight, "首节 1-2节");
  assert.equal(weekend.chipBadge, "08:30");
  assert.match(weekend.content, /周六\n上午 1-2节 · 周六课程/);
  assert.match(weekend.content, /周日\n下午 5-6节 · 周日课程/);

  const weekdaysOnly = normalizeCourses([
    course({ dgksdm: "mon", zc: "9", xq: "1" }),
  ]);
  assert.deepEqual(
    buildDailyCourseReminderEvents(
      weekdaysOnly,
      anchor,
      new Date(2026, 9, 30, 12),
      1,
    ),
    [],
  );
});

test("exports calendar events with the official period boundaries", () => {
  const courses = normalizeCourses([
    course({ dgksdm: "calendar", zc: "1", xq: "1", jcdm2: "01,02" }),
  ]);
  const ics = toIcs(courses, new Date(2026, 9, 26));
  assert.match(ics, /DTSTART:20261026T003000Z/);
  assert.match(ics, /DTEND:20261026T020500Z/);
});

test("a horizontal drag on the board steps to the neighbouring week", () => {
  // Drag left => next week, drag right => previous week.
  assert.equal(swipeWeekDelta({ dx: -120, dy: 10, duration: 300 }), 1);
  assert.equal(swipeWeekDelta({ dx: 120, dy: -10, duration: 300 }), -1);
  assert.equal(swipeWeekDelta({ dx: -48, dy: 0, duration: 300 }), 1);
  assert.equal(swipeWeekDelta({ dx: 48, dy: 0, duration: 300 }), -1);
});

test("taps, vertical scrolling and slow drags never change the week", () => {
  assert.equal(swipeWeekDelta({ dx: 4, dy: 3, duration: 90 }), 0);
  assert.equal(swipeWeekDelta({ dx: 20, dy: -160, duration: 400 }), 0);
  assert.equal(swipeWeekDelta({ dx: 40, dy: 0, duration: 300 }), 0);
  assert.equal(swipeWeekDelta({ dx: 90, dy: 100, duration: 300 }), 0);
  assert.equal(swipeWeekDelta({ dx: -160, dy: 0, duration: 1500 }), 0);
  assert.equal(swipeWeekDelta({ dx: Number.NaN, dy: 0, duration: 300 }), 0);
});

test("does not merge morning and afternoon classes across lunch break and merges order-independently", () => {
  const acrossLunch = normalizeCourses([
    course({ dgksdm: "am", jcdm2: "03,04" }),
    course({ dgksdm: "pm", jcdm2: "05,06" }),
  ]);
  assert.equal(acrossLunch.length, 2);
  assert.deepEqual(
    acrossLunch.map((item) => item.periods),
    [[3, 4], [5, 6]],
  );

  const outOfOrder = normalizeCourses([
    course({ dgksdm: "p1", jcdm2: "05,06" }),
    course({ dgksdm: "p3", jcdm2: "08" }),
    course({ dgksdm: "p2", jcdm2: "07" }),
  ]);
  assert.equal(outOfOrder.length, 1);
  assert.deepEqual(outOfOrder[0].periods, [5, 6, 7, 8]);
});

test("detectCurrentWeek picks nearest week on exam/gap weeks instead of jumping to week 1", () => {
  const courses = normalizeCourses([
    course({ zc: "1" }),
    course({ zc: "16" }),
  ]);
  const anchor = { week: 9, monday: new Date(2026, 9, 26) };
  // 8 weeks after week 9 => week 17 (not in [1, 16]), should pick nearest = 16, not 1.
  assert.equal(detectCurrentWeek(courses, new Date(2026, 11, 22), anchor), 16);

  // Without an explicit anchor, detectCurrentWeek estimates academic week from semester start
  // instead of always returning week 1.
  const fullTerm = normalizeCourses(
    Array.from({ length: 18 }, (_, i) => course({ zc: String(i + 1) })),
  );
  assert.equal(detectCurrentWeek(fullTerm, new Date(2026, 9, 27), null), 9);
});

test("toIcs emits distinct UIDs for multiple meetings of the same course in the same week", () => {
  const courses = normalizeCourses([
    course({ dgksdm: "same-id", zc: "5", xq: "2", jcdm2: "01,02" }),
    course({ dgksdm: "same-id", zc: "5", xq: "4", jcdm2: "05,06" }),
  ]);
  const ics = toIcs(courses, new Date(2026, 8, 1));
  const uids = [...ics.matchAll(/^UID:(.+)$/gm)].map((m) => m[1]);
  assert.equal(uids.length, 2);
  assert.notEqual(uids[0], uids[1]);
});

test("daily course reminders skip Saturday duplicates and empty course lists", () => {
  const anchor = { week: 9, monday: new Date(2026, 9, 26) };
  assert.deepEqual(buildDailyCourseReminderEvents([], anchor, new Date(2026, 9, 26, 12), 10), []);

  const sundayCourse = normalizeCourses([
    course({ dgksdm: "sun", zc: "9", xq: "7", jcdm2: "01,02", kcmc: "周日实验" }),
  ]);
  // Saturday 12:00 => should skip Saturday 18:00 reminder since Friday already covered Sunday.
  const events = buildDailyCourseReminderEvents(
    sundayCourse,
    anchor,
    new Date(2026, 9, 31, 12),
    2,
  );
  assert.ok(events.every((e) => new Date(e.notifyAt).getDay() !== 6));
});

test("buildCalendarSyncEvents filters out ended entries and includes upcoming courses and exams", () => {
  const courses = normalizeCourses([
    course({ dgksdm: "past", zc: "1", xq: "1", jcdm2: "01,02", kcmc: "已结束课程" }),
    course({ dgksdm: "future", zc: "15", xq: "3", jcdm2: "03,04", kcmc: "未来课程", jxcdmc: "教2-527" }),
  ]);
  const exams = [
    {
      id: "ex-past",
      course: "已考完科目",
      date: "2026-09-10",
      time: "09:00-11:00",
      location: "教1-101",
    },
    {
      id: "ex-future",
      course: "概率论",
      date: "2026-12-20",
      time: "14:30-16:30",
      location: "教3-201",
    },
  ];
  const events = buildCalendarSyncEvents(courses, exams, {
    firstWeekMonday: new Date(2026, 7, 31),
    includeCourses: true,
    includeExams: true,
    courseLeadMinutes: 25,
    examLeadMinutes: 45,
    now: new Date(2026, 11, 1, 8, 0),
  });
  assert.equal(events.length, 2);
  assert.equal(events[0].kind, "course");
  assert.equal(events[0].title, "未来课程");
  assert.equal(events[0].location, "教2-527");
  assert.equal(events[0].reminderMinutes, 25);
  assert.equal(events[1].kind, "exam");
  assert.equal(events[1].title, "考试 · 概率论");
  assert.equal(events[1].location, "教3-201");
  assert.equal(events[1].reminderMinutes, 45);
});

test("toIcs appends VALARM reminders and optional exams", () => {
  const courses = normalizeCourses([
    course({ dgksdm: "alarm-1", zc: "5", xq: "2", jcdm2: "01,02", kcmc: "信号与系统" }),
  ]);
  const exams = [
    {
      id: "ex-1",
      course: "数字图像处理",
      date: "2026-12-22",
      time: "09:00-11:00",
      location: "教2-527",
    },
  ];
  const ics = toIcs(courses, new Date(2026, 7, 31), {
    exams,
    courseLeadMinutes: 20,
    examLeadMinutes: 40,
    includeAlarms: true,
  });
  assert.match(ics, /BEGIN:VALARM[\s\S]*?TRIGGER:-PT20M[\s\S]*?END:VALARM/);
  assert.match(ics, /SUMMARY:考试 · 数字图像处理/);
  assert.match(ics, /BEGIN:VALARM[\s\S]*?TRIGGER:-PT40M[\s\S]*?END:VALARM/);
});

test("buildCalendarSyncEvents includes pending DDLs with 2h sprint + 09:00 milestone reminders and skips done DDLs", () => {
  const tasks = [
    {
      id: "task-done",
      title: "已交作业",
      dueDate: "2099-12-15",
      dueTime: "23:59",
      done: true,
      milestones: ["1d", "0d"],
    },
    {
      id: "task-open",
      title: "嵌入式实验报告",
      course: "嵌入式系统",
      dueDate: "2099-12-12",
      dueTime: "23:59",
      done: false,
      milestones: ["1d", "0d"],
    },
  ];
  const events = buildCalendarSyncEvents([], [], {
    tasks,
    includeCourses: false,
    includeExams: false,
    includeTasks: true,
    now: new Date(2099, 11, 10, 14, 0),
  });
  assert.equal(events.length, 1);
  assert.equal(events[0].kind, "task");
  assert.equal(events[0].taskId, "task-open");
  assert.equal(events[0].title, "DDL · 嵌入式实验报告");
  assert.equal(events[0].location, "嵌入式系统");
  // startAt = 23:29, sprint at 21:59 => 90min; 0d 09:00 => 869min; 1d 09:00 => 2309min.
  assert.deepEqual(events[0].reminderMinutesList, [90, 869, 2309]);

  const ics = toIcs([], new Date(2026, 7, 31), { tasks, includeAlarms: true });
  assert.match(ics, /SUMMARY:DDL · 嵌入式实验报告/);
  assert.doesNotMatch(ics, /已交作业/);
  assert.match(ics, /TRIGGER:-PT90M/);

  // Urgent DDL already inside the final 2-hour window must still get a 0-minute fallback alert.
  const urgentEvents = buildCalendarSyncEvents([], [], {
    tasks: [
      {
        id: "task-urgent",
        title: "加急作业",
        dueDate: "2026-12-10",
        dueTime: "15:00",
        done: false,
        milestones: ["0d"],
      },
    ],
    includeCourses: false,
    includeExams: false,
    includeTasks: true,
    now: new Date(2026, 11, 10, 14, 0),
  });
  assert.deepEqual(urgentEvents[0].reminderMinutesList, [0]);
});

test("toIcs folds long UTF-8 lines at 75 octets per RFC 5545", () => {
  const courses = normalizeCourses([
    course({
      dgksdm: "long-1",
      zc: "5",
      xq: "2",
      jcdm2: "01,02",
      kcmc: "非常长的一门测试课程名称用于验证日历折行是否严格不超过七十五字节",
      jxbmc: "信息工程24(1)班,信息工程24(2)班,信息工程24(3)班,信息工程24(4)班",
    }),
  ]);
  const ics = toIcs(courses, new Date(2026, 7, 31));
  const encoder = new TextEncoder();
  const physicalLines = ics.split("\r\n");
  assert.ok(physicalLines.some((line) => line.startsWith(" ")));
  for (const line of physicalLines) {
    assert.ok(encoder.encode(line).length <= 75, `Line exceeded 75 bytes: ${line}`);
  }
});




