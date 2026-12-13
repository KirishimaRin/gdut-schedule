import test from "node:test";
import assert from "node:assert/strict";
import {
  calculateWeightedGpa,
  estimateGpaFromScore,
  estimateScoreFromSplits,
  filterGradesByNature,
  formatGradeGpa,
  gradeNature,
  groupGradesBySemester,
  isHiddenGradeScore,
  normalizeGrades,
  parseGradeResponse,
  summarizeGradeData,
} from "../app/src/grades.js";

const row = (overrides = {}) => ({
  kcmc: "数字图像处理",
  zcj: "92",
  cjjd: "4.2",
  xf: "3.0",
  zxs: "48",
  xnxqdm: "202601",
  xnxqmc: "2026-2027 学年 第一学期",
  xdfsmc: "必修",
  kcdlmc: "专业教育",
  kcflmc: "专业课",
  ksxzmc: "考试",
  cjfsmc: "百分制",
  ...overrides,
});

test("parses the confirmed GDUT grade fields without changing the raw score", () => {
  const result = parseGradeResponse(
    JSON.stringify({
      rows: [
        row({
          kcmc: "数字图像处理",
          zcj: "优秀",
          cjjd: "4.5",
          isactive: "1",
          bz: "课程备注",
        }),
      ],
      total: 1,
    }),
  );

  assert.equal(result.total, 1);
  assert.equal(result.grades.length, 1);
  assert.deepEqual(
    {
      course: result.grades[0].course,
      score: result.grades[0].score,
      gpa: result.grades[0].gpa,
      credit: result.grades[0].credit,
      termCode: result.grades[0].termCode,
      termName: result.grades[0].termName,
      note: result.grades[0].note,
    },
    {
      course: "数字图像处理",
      score: "优秀",
      gpa: 4.5,
      credit: 3,
      termCode: "202601",
      termName: "2026-2027 学年 第一学期",
      note: "课程备注",
    },
  );
});

test("groups every semester and orders newer terms first", () => {
  const semesters = groupGradesBySemester(
    normalizeGrades([
      row({ kcmc: "旧学期课程", xnxqdm: "202502", xnxqmc: "2025-2026 学年 第二学期" }),
      row({ kcmc: "新学期课程", xnxqdm: "202601", xnxqmc: "2026-2027 学年 第一学期" }),
      row({ kcmc: "旧学期另一门", xnxqdm: "202502", xnxqmc: "2025-2026 学年 第二学期" }),
    ]),
  );

  assert.deepEqual(
    semesters.map((semester) => semester.code),
    ["202601", "202502"],
  );
  assert.equal(semesters[0].courseCount, 1);
  assert.equal(semesters[1].courseCount, 2);
  assert.equal(semesters[1].label, "第二学期");
});

test("calculates semester and cumulative GPA with credit weighting", () => {
  const semesterGrades = normalizeGrades([
    row({ kcmc: "A", cjjd: "4.0", xf: "3" }),
    row({ kcmc: "B", cjjd: "3.0", xf: "2" }),
  ]);
  const semester = calculateWeightedGpa(semesterGrades);
  assert.equal(semester.gpa, 3.6);
  assert.equal(semester.credits, 5);
  assert.equal(semester.includedCount, 2);

  const summary = summarizeGradeData(
    normalizeGrades([
      ...semesterGrades,
      row({
        kcmc: "C",
        cjjd: "2.5",
        xf: "4",
        xnxqdm: "202602",
        xnxqmc: "2026-2027 学年 第二学期",
      }),
      row({
        kcmc: "D",
        cjjd: "0",
        xf: "1",
        xnxqdm: "202602",
        xnxqmc: "2026-2027 学年 第二学期",
      }),
    ]),
  );
  assert.equal(summary.semesterCount, 2);
  assert.equal(summary.semesters[0].gpa, 2);
  assert.equal(summary.cumulative.gpa, 2.8);
  assert.equal(summary.cumulative.credits, 10);
  assert.equal(summary.cumulative.includedCount, 4);
});

test("keeps scores that cannot be included in GPA and never invents a point scale", () => {
  const grades = normalizeGrades([
    row({ kcmc: "通过制课程", zcj: "通过", cjjd: "", xf: "1.0" }),
    row({ kcmc: "待录入绩点", zcj: "88", cjjd: "", xf: "2.0" }),
    row({ kcmc: "学分缺失", zcj: "90", cjjd: "4.0", xf: "" }),
  ]);
  const result = calculateWeightedGpa(grades);
  assert.equal(result.gpa, null);
  assert.equal(result.includedCount, 0);
  assert.equal(result.excludedCount, 3);
  assert.equal(grades[0].score, "通过");
  assert.equal(grades[0].gpa, null);
});

test("an empty rows array is a valid no-grades result", () => {
  const result = parseGradeResponse('{"rows":[],"total":0}');
  assert.equal(result.total, 0);
  assert.deepEqual(result.grades, []);
  assert.deepEqual(summarizeGradeData(result.grades).semesters, []);
});

test("accepts a data-wrapped response and derives a term name from the code", () => {
  const result = parseGradeResponse(
    JSON.stringify({
      data: {
        rows: [row({ kcmc: "操作系统", xnxqmc: "" })],
        total: 1,
      },
    }),
  );
  assert.equal(result.grades[0].termCode, "202601");
  assert.equal(result.grades[0].termName, "2026-2027 学年 第一学期");
  assert.equal(result.grades[0].termLabel, "第一学期");
});

test("cached normalized grades survive a reload with their GPA metadata", () => {
  const [first] = normalizeGrades([row()]);
  const [cached] = normalizeGrades([first]);
  assert.equal(cached.course, first.course);
  assert.equal(cached.credit, 3);
  assert.equal(cached.gpa, 4.2);
  assert.equal(cached.termCode, "202601");
  assert.equal(calculateWeightedGpa([cached]).gpa, 4.2);
});

test("formats GPA to three decimals and rejects malformed responses", () => {
  assert.equal(formatGradeGpa(3.6), "3.600");
  assert.equal(formatGradeGpa(null), "—");
  assert.throws(
    () => parseGradeResponse('{"success":false,"message":"登录已失效"}'),
    /登录已失效/,
  );
  assert.throws(() => parseGradeResponse("<html>login</html>"), /无法识别/);
});

test("parses leading-dot and fullwidth decimals without 10x inflation or stray text digits", () => {
  const grades = normalizeGrades([
    row({ kcmc: "实验课", cjjd: ".8", xf: ".5" }),
    row({ kcmc: "全角小数", cjjd: "３．５", xf: "１．５" }),
    row({ kcmc: "文字含数字", cjjd: "补考2次", xf: "2.0" }),
  ]);

  assert.equal(grades[0].gpa, 0.8);
  assert.equal(grades[0].credit, 0.5);
  assert.equal(grades[1].gpa, 3.5);
  assert.equal(grades[1].credit, 1.5);
  assert.equal(grades[2].gpa, null);

  const summary = calculateWeightedGpa(grades);
  assert.equal(summary.credits, 2);
  assert.equal(summary.includedCount, 2);
  assert.equal(Number(summary.gpa.toFixed(3)), 2.825);
});

test("excludes inactive or superseded grades (isactive=0) from GPA and credit totals", () => {
  const grades = normalizeGrades([
    row({ kcmc: "高等数学", cjjd: "1.0", xf: "4.0", isactive: "0" }),
    row({ kcmc: "高等数学", cjjd: "4.0", xf: "4.0", isactive: "1" }),
  ]);
  const summary = summarizeGradeData(grades);
  assert.equal(summary.cumulative.includedCount, 1);
  assert.equal(summary.cumulative.credits, 4);
  assert.equal(summary.cumulative.gpa, 4);
  assert.equal(summary.semesters[0].totalCredits, 4);
});

test("deduplicates paginated grade rows and supersedes same-term makeup/retake duplicates", () => {
  const grades = normalizeGrades([
    row({ kcmc: "操作系统", cjdm: "C001", zcj: "88", cjjd: "3.8", xf: "3.0" }),
    row({ kcmc: "操作系统", cjdm: "C001", zcj: "88", cjjd: "3.8", xf: "3.0" }),
    row({ kcmc: "概率论", zcj: "52", cjjd: "0.0", xf: "3.0", ksxzmc: "正常考试" }),
    row({ kcmc: "概率论", zcj: "75", cjjd: "2.5", xf: "3.0", ksxzmc: "补考" }),
    row({ kcmc: "大学体育", xnxqdm: "202501", zcj: "90", cjjd: "4.0", xf: "1.0" }),
    row({ kcmc: "大学体育", xnxqdm: "202502", zcj: "85", cjjd: "3.5", xf: "1.0" }),
  ]);
  assert.equal(grades.length, 5);
  const summary = summarizeGradeData(grades);
  assert.equal(summary.cumulative.includedCount, 4);
  assert.equal(summary.cumulative.credits, 8);
  assert.equal(
    Number(summary.cumulative.gpa.toFixed(3)),
    Number(((3.8 * 3 + 2.5 * 3 + 4.0 * 1 + 3.5 * 1) / 8).toFixed(3)),
  );
});

test("cross-term retakes supersede failed earlier attempts without merging normal multi-term courses", () => {
  const grades = normalizeGrades([
    row({ kcmc: "高等数学", xnxqdm: "202501", zcj: "45", cjjd: "0.0", xf: "4.0", xdfsmc: "初修", ksxzmc: "正常考试" }),
    row({ kcmc: "高等数学", xnxqdm: "202502", zcj: "82", cjjd: "3.2", xf: "4.0", xdfsmc: "重修", ksxzmc: "重修" }),
    row({ kcmc: "大学体育", xnxqdm: "202501", zcj: "90", cjjd: "4.0", xf: "1.0", xdfsmc: "初修", ksxzmc: "正常考试" }),
    row({ kcmc: "大学体育", xnxqdm: "202502", zcj: "85", cjjd: "3.5", xf: "1.0", xdfsmc: "初修", ksxzmc: "正常考试" }),
  ]);
  const summary = summarizeGradeData(grades);
  assert.equal(summary.cumulative.includedCount, 3);
  assert.equal(summary.cumulative.credits, 6);
  assert.equal(
    Number(summary.cumulative.gpa.toFixed(3)),
    Number(((3.2 * 4 + 4.0 * 1 + 3.5 * 1) / 6).toFixed(3)),
  );
});

test("gradeDedupeKey does not drop distinct courses or terms that share cjdm", () => {
  const grades = normalizeGrades([
    row({ kcmc: "操作系统", xnxqdm: "202501", cjdm: "01", zcj: "90", cjjd: "4.0", xf: "3.0" }),
    row({ kcmc: "计算机网络", xnxqdm: "202501", cjdm: "01", zcj: "85", cjjd: "3.5", xf: "3.0" }),
    row({ kcmc: "操作系统", xnxqdm: "202501", cjdm: "01", zcj: "90", cjjd: "4.0", xf: "3.0" }),
  ]);
  assert.equal(grades.length, 2);
});

test("gradeDedupeKey preserves distinct course codes with identical name and score in the same term", () => {
  const grades = normalizeGrades([
    row({ kcmc: "专业实验", kcbh: "CS101", xnxqdm: "202501", zcj: "90", cjjd: "4.0", xf: "1.0" }),
    row({ kcmc: "专业实验", kcbh: "CS102", xnxqdm: "202501", zcj: "90", cjjd: "4.0", xf: "1.0" }),
    row({ kcmc: "专业实验", kcbh: "CS101", xnxqdm: "202501", zcj: "90", cjjd: "4.0", xf: "1.0" }),
  ]);
  assert.equal(grades.length, 2);
});

test("normalizes split-score breakdown fields (cj1-cj4 / bl1-bl4), survives cache reload, and counts detailCount", () => {
  const parsed = parseGradeResponse(
    JSON.stringify({
      rows: [
        row({
          kcmc: "现代通信网",
          kcbh: "TMP5943",
          zcj: "86",
          cjjd: "3.6",
          xf: "2.0",
          cj1: "96",
          bl1: "20",
          cj2: "95",
          bl2: "20",
          cj3: "",
          bl3: "",
          cj4: "80",
          bl4: "60",
          lcjteaxm: "赖峻",
          cjsj: "2026-12-05 08:44:46",
        }),
        row({
          kcmc: "工程实训",
          kcbh: "PRJ1008",
          zcj: "优秀",
          cjjd: "4.5",
          xf: "1.5",
        }),
      ],
      total: 2,
    }),
  );
  assert.equal(parsed.grades.length, 2);
  const comm = parsed.grades[0];
  assert.equal(comm.teacher, "赖峻");
  assert.equal(comm.publishedAt, "2026-12-05 08:44:46");
  assert.deepEqual(comm.splits, [
    { key: "usual", label: "平时", score: "96", ratio: 20 },
    { key: "lab", label: "实验", score: "95", ratio: 20 },
    { key: "final", label: "期末卷面", score: "80", ratio: 60 },
  ]);
  assert.deepEqual(parsed.grades[1].splits, []);

  // Survives cache reload via normalizeGrades
  const reloaded = normalizeGrades(JSON.parse(JSON.stringify(parsed.grades)));
  assert.deepEqual(reloaded[0].splits, comm.splits);
  assert.equal(reloaded[0].teacher, "赖峻");

  const summary = summarizeGradeData(reloaded);
  assert.equal(summary.detailCount, 1);
});

test("classifies required vs elective courses and calculates separate GPAs", () => {
  const parsed = parseGradeResponse(
    JSON.stringify({
      rows: [
        row({ cjdm: "R1", kcmc: "通信原理", xdfsmc: "必修", xf: "3.0", cjjd: "3.4", zcj: "84" }),
        row({ cjdm: "R2", kcmc: "数字信号处理", xdfsmc: "专业必修", xf: "3.0", cjjd: "4.0", zcj: "90" }),
        row({ cjdm: "E1", kcmc: "爱情心理学", xdfsmc: "选修", xf: "1.5", cjjd: "4.6", zcj: "96" }),
        row({ cjdm: "E2", kcmc: "现代艺术鉴赏", xdfsmc: "公选", xf: "1.5", cjjd: "4.2", zcj: "92" }),
      ],
      total: 4,
    }),
  );

  assert.equal(gradeNature(parsed.grades[0]), "required");
  assert.equal(gradeNature(parsed.grades[1]), "required");
  assert.equal(gradeNature(parsed.grades[2]), "elective");
  assert.equal(gradeNature(parsed.grades[3]), "elective");

  const requiredSummary = summarizeGradeData(filterGradesByNature(parsed.grades, "required"));
  const electiveSummary = summarizeGradeData(filterGradesByNature(parsed.grades, "elective"));
  assert.equal(requiredSummary.courseCount, 2);
  assert.equal(formatGradeGpa(requiredSummary.cumulative.gpa), "3.700");
  assert.equal(electiveSummary.courseCount, 2);
  assert.equal(formatGradeGpa(electiveSummary.cumulative.gpa), "4.400");
});

test("estimates score and GPA from split scores when main score is hidden or pending evaluation", () => {
  assert.equal(isHiddenGradeScore(""), true);
  assert.equal(isHiddenGradeScore("未评教"), true);
  assert.equal(isHiddenGradeScore("***"), true);
  assert.equal(isHiddenGradeScore("88"), false);

  const parsed = parseGradeResponse(
    JSON.stringify({
      rows: [
        // Case 1: Main score masked ("未评教") even with placeholder cjjd="0", detail splits complete (20% + 20% + 60% = 100%)
        // 96*0.2 + 95*0.2 + 80*0.6 = 19.2 + 19 + 48 = 86.2 -> 86 -> GPA 3.6
        row({
          cjdm: "U1",
          kcmc: "现代通信网",
          zcj: "未评教",
          cjjd: "0",
          xf: "2.0",
          cj1: "96",
          bl1: "20",
          cj2: "95",
          bl2: "20",
          cj4: "80",
          bl4: "60",
        }),
        // Case 2: Recovered from review-application endpoint (has zcj, no cjjd)
        row({
          cjdm: "U2",
          kcmc: "数字图像处理",
          zcj: "92",
          cjjd: "",
          xf: "3.0",
          _scoreSource: "apply",
          cj1: "95",
          bl1: "30",
          cj4: "91",
          bl4: "70",
        }),
        // Case 3: Partial splits only (30% usual score recorded, final missing) -> must NOT fabricate total score
        row({
          cjdm: "U3",
          kcmc: "编译原理",
          zcj: "",
          cjjd: "",
          xf: "3.0",
          cj1: "90",
          bl1: "30",
        }),
      ],
      total: 3,
    }),
  );

  const [estimatedCourse, applyCourse, partialCourse] = parsed.grades;
  assert.equal(estimatedCourse.score, "86");
  assert.equal(estimatedCourse.scoreSource, "estimated");
  assert.equal(estimatedCourse.gpa, 3.6);
  assert.equal(estimatedCourse.gpaEstimated, true);

  assert.equal(applyCourse.score, "92");
  assert.equal(applyCourse.scoreSource, "apply");
  assert.equal(applyCourse.gpa, 4.2);
  assert.equal(applyCourse.gpaEstimated, true);

  assert.equal(partialCourse.score, "");
  assert.equal(partialCourse.scoreSource, "");
  assert.equal(partialCourse.gpa, null);
  assert.equal(partialCourse.gpaEstimated, false);

  // Survives cache reload via normalizeGrades
  const reloaded = normalizeGrades(JSON.parse(JSON.stringify(parsed.grades)));
  assert.equal(reloaded[0].scoreSource, "estimated");
  assert.equal(reloaded[0].gpaEstimated, true);
  assert.equal(reloaded[1].scoreSource, "apply");
  assert.equal(reloaded[1].gpaEstimated, true);

  // Weighted GPA includes U1 (3.6 * 2) and U2 (4.2 * 3) = (7.2 + 12.6) / 5 = 3.96
  const summary = summarizeGradeData(reloaded);
  assert.equal(summary.cumulative.includedCount, 2);
  assert.equal(formatGradeGpa(summary.cumulative.gpa), "3.960");

  // Helper edge cases
  assert.equal(estimateScoreFromSplits([{ score: "90", ratio: 30 }]), null);
  assert.equal(estimateGpaFromScore("55"), 0);
  assert.equal(estimateGpaFromScore("优秀"), 4.5);
  assert.equal(estimateGpaFromScore("通过"), null);
});
