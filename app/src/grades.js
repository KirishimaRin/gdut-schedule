const GRADE_FIELDS = {
  course: ["kcmc", "course"],
  courseCode: ["kcbh", "kcdm", "courseCode"],
  score: ["zcj", "score"],
  gpa: ["cjjd", "gpaText", "gpa"],
  credit: ["xf", "creditText", "credit"],
  hours: ["zxs", "hours"],
  termCode: ["xnxqdm", "termCode"],
  termName: ["xnxqmc", "termName"],
  studyMode: ["xdfsmc", "studyMode"],
  courseCategory: ["kcdlmc", "courseCategory"],
  courseType: ["kcflmc", "courseType"],
  assessmentType: ["ksxzmc", "assessmentType"],
  gradeMethod: ["cjfsmc", "gradeMethod"],
  effective: ["isactive", "effective"],
  scoreCode: ["cjdm", "scoreCode"],
  scoreNote: ["cjbzmc", "scoreNote"],
  note: ["bz", "note"],
  teacher: ["lcjteaxm", "teacher"],
  publishedAt: ["cjsj", "publishedAt"],
};

const SPLIT_SPECS = [
  { key: "usual", label: "平时", scoreField: "cj1", ratioField: "bl1" },
  { key: "lab", label: "实验", scoreField: "cj2", ratioField: "bl2" },
  { key: "mid", label: "期中", scoreField: "cj3", ratioField: "bl3" },
  { key: "final", label: "期末卷面", scoreField: "cj4", ratioField: "bl4" },
];

function normalizeGradeSplits(record) {
  if (Array.isArray(record?.splits)) {
    const cleaned = [];
    for (const item of record.splits) {
      if (!item || typeof item !== "object") continue;
      const key = cleanGradeText(item.key);
      const label = cleanGradeText(item.label);
      const score = cleanGradeText(item.score);
      if (!key || !label || !score) continue;
      const ratioNum = gradeNumber(item.ratio);
      cleaned.push({
        key,
        label,
        score,
        ratio: Number.isFinite(ratioNum) && ratioNum > 0 ? ratioNum : null,
      });
    }
    if (cleaned.length) return cleaned;
  }

  const lowerCaseRecord = Object.fromEntries(
    Object.entries(record || {}).map(([key, value]) => [key.toLowerCase(), value]),
  );
  const splits = [];
  for (const spec of SPLIT_SPECS) {
    const rawScore = record?.[spec.scoreField] ?? lowerCaseRecord[spec.scoreField];
    const score = cleanGradeText(rawScore);
    if (!score || score === "-" || score === "—") continue;
    const rawRatio = record?.[spec.ratioField] ?? lowerCaseRecord[spec.ratioField];
    const ratioNum = gradeNumber(String(rawRatio ?? "").replace(/%/g, ""));
    splits.push({
      key: spec.key,
      label: spec.label,
      score,
      ratio: Number.isFinite(ratioNum) && ratioNum > 0 ? ratioNum : null,
    });
  }
  return splits;
}

export function isHiddenGradeScore(value) {
  const text = cleanGradeText(value);
  if (!text) return true;
  if (text === "-" || text === "--" || text === "—" || /^\*+$/.test(text)) {
    return true;
  }
  return /评教|评价|隐藏|未公开|待公布|待审核|未注册/.test(text);
}

export function estimateScoreFromSplits(splits) {
  if (!Array.isArray(splits) || !splits.length) return null;
  const weightedItems = splits.filter(
    (item) => Number.isFinite(item?.ratio) && item.ratio > 0,
  );
  if (!weightedItems.length) return null;
  let ratioSum = 0;
  let weightedSum = 0;
  for (const item of weightedItems) {
    const num = gradeNumber(item.score);
    if (!Number.isFinite(num)) return null;
    ratioSum += item.ratio;
    weightedSum += num * item.ratio;
  }
  const isPercentScale = ratioSum >= 99 && ratioSum <= 101;
  const isDecimalScale = ratioSum >= 0.99 && ratioSum <= 1.01;
  if (!isPercentScale && !isDecimalScale) return null;
  const computed = Math.max(0, Math.round(weightedSum / ratioSum));
  return String(computed);
}

export function estimateGpaFromScore(score) {
  if (isHiddenGradeScore(score)) return null;
  const text = cleanGradeText(score);
  const num = gradeNumber(text);
  if (Number.isFinite(num)) {
    if (num < 60) return 0;
    return Math.min(5, Math.round(((num - 50) / 10) * 100) / 100);
  }
  if (/^(?:优秀|优)$/.test(text)) return 4.5;
  if (/^(?:良好|良)$/.test(text)) return 3.5;
  if (/^(?:中等|中)$/.test(text)) return 2.5;
  if (/^(?:及格)$/.test(text)) return 1.5;
  if (/^(?:不及格|缺考|作弊)$/.test(text)) return 0;
  return null;
}

function cleanGradeText(value) {
  if (value == null) return "";
  if (Array.isArray(value)) {
    return value.map(cleanGradeText).filter(Boolean).join("、");
  }
  return String(value).replace(/\s+/g, " ").trim();
}

function gradeField(record, aliases) {
  const lowerCaseRecord = Object.fromEntries(
    Object.entries(record).map(([key, value]) => [key.toLowerCase(), value]),
  );
  for (const alias of aliases) {
    const value = record[alias] ?? lowerCaseRecord[alias.toLowerCase()];
    const text = cleanGradeText(value);
    if (text) return text;
  }
  return "";
}

function gradeNumber(value) {
  const text = cleanGradeText(value)
    .replace(/[０-９]/g, (digit) =>
      String.fromCharCode(digit.charCodeAt(0) - 0xfee0),
    )
    .replace(/．/g, ".")
    .replace(/－/g, "-")
    .replace(/[，,\s]/g, "");
  if (!text || text === "-" || text === "—") return null;
  if (!/^[+-]?(?:\d+(?:\.\d+)?|\.\d+)$/.test(text)) return null;
  const number = Number(text);
  return Number.isFinite(number) ? number : null;
}

function normalizedTermCode(value) {
  const text = cleanGradeText(value);
  return /^\d{6}$/.test(text) ? text : "";
}

function termNameFromCode(code) {
  if (!/^\d{6}$/.test(code)) return "";
  const year = Number(code.slice(0, 4));
  const term = code.slice(4);
  const labels = { "01": "第一学期", "02": "第二学期", "03": "第三学期" };
  return `${year}-${year + 1} 学年 ${labels[term] || `第${term}学期`}`;
}

function termLabelFromCode(code, termName) {
  const name = cleanGradeText(termName);
  const named = name.match(/第[一二三四五六七八九十\d]+学期/);
  if (named) return named[0];
  if (code.endsWith("01")) return "第一学期";
  if (code.endsWith("02")) return "第二学期";
  if (code.endsWith("03")) return "第三学期";
  return "学期";
}

function termSortKey(code, termName) {
  if (/^\d{6}$/.test(code)) return Number(code);
  const text = cleanGradeText(termName);
  const years = text.match(/\d{4}/g) || [];
  const year = Number(years[0]) || 0;
  const term = /第三学期|第3学期/.test(text)
    ? "03"
    : /第二学期|第2学期/.test(text)
      ? "02"
      : /第一学期|第1学期/.test(text)
        ? "01"
        : "00";
  return Number(`${year}${term}`);
}

function normalizeGrade(record) {
  if (!record || typeof record !== "object" || Array.isArray(record)) return null;
  const course = gradeField(record, GRADE_FIELDS.course);
  if (!course) return null;

  const termCode = normalizedTermCode(gradeField(record, GRADE_FIELDS.termCode));
  const savedTermName = gradeField(record, GRADE_FIELDS.termName);
  const termName = savedTermName || termNameFromCode(termCode) || "学期未标注";
  const splits = normalizeGradeSplits(record);
  const rawScore = gradeField(record, GRADE_FIELDS.score);
  const incomingSource = cleanGradeText(record?._scoreSource ?? record?.scoreSource);
  const rawScoreHidden = isHiddenGradeScore(rawScore);
  let score = rawScore;
  let scoreSource = incomingSource;
  if (rawScoreHidden) {
    const estimatedScore = estimateScoreFromSplits(splits);
    if (estimatedScore != null) {
      score = estimatedScore;
      scoreSource = "estimated";
    }
  }

  let gpaText = rawScoreHidden ? "" : gradeField(record, GRADE_FIELDS.gpa);
  let gpa = gradeNumber(gpaText);
  let gpaEstimated = Boolean(record?.gpaEstimated);
  if (
    gpa == null &&
    (scoreSource === "apply" || scoreSource === "estimated") &&
    !isHiddenGradeScore(score)
  ) {
    const derivedGpa = estimateGpaFromScore(score);
    if (Number.isFinite(derivedGpa)) {
      gpa = derivedGpa;
      gpaText = Number.isInteger(Math.round(derivedGpa * 100) / 10)
        ? derivedGpa.toFixed(1)
        : derivedGpa.toFixed(2);
      gpaEstimated = true;
    }
  }
  const creditText = gradeField(record, GRADE_FIELDS.credit);

  return {
    course,
    courseCode: gradeField(record, GRADE_FIELDS.courseCode),
    score,
    scoreSource,
    gpaText,
    gpa,
    gpaEstimated,
    creditText,
    credit: gradeNumber(creditText),
    hours: gradeField(record, GRADE_FIELDS.hours),
    termCode,
    termName,
    termLabel: termLabelFromCode(termCode, termName),
    termSortKey: termSortKey(termCode, termName),
    studyMode: gradeField(record, GRADE_FIELDS.studyMode),
    courseCategory: gradeField(record, GRADE_FIELDS.courseCategory),
    courseType: gradeField(record, GRADE_FIELDS.courseType),
    assessmentType: gradeField(record, GRADE_FIELDS.assessmentType),
    gradeMethod: gradeField(record, GRADE_FIELDS.gradeMethod),
    effective: gradeField(record, GRADE_FIELDS.effective),
    scoreCode: gradeField(record, GRADE_FIELDS.scoreCode),
    scoreNote: gradeField(record, GRADE_FIELDS.scoreNote),
    note: gradeField(record, GRADE_FIELDS.note),
    teacher: gradeField(record, GRADE_FIELDS.teacher),
    publishedAt: gradeField(record, GRADE_FIELDS.publishedAt),
    splits,
  };
}

function gradeDedupeKey(grade) {
  if (grade.scoreCode) {
    return [
      "code",
      grade.scoreCode,
      grade.termCode || grade.termName,
      grade.courseCode,
      grade.course,
      grade.assessmentType,
      grade.studyMode,
      grade.effective,
    ].join("|");
  }
  return [
    grade.termCode || grade.termName,
    grade.courseCode,
    grade.course,
    grade.score,
    grade.gpaText,
    grade.creditText,
    grade.assessmentType,
    grade.studyMode,
    grade.effective,
  ].join("|");
}

export function normalizeGrades(records) {
  const seen = new Set();
  const normalized = [];
  for (const record of records || []) {
    const grade = normalizeGrade(record);
    if (!grade) continue;
    const key = gradeDedupeKey(grade);
    if (seen.has(key)) continue;
    seen.add(key);
    normalized.push(grade);
  }
  return normalized;
}

function isRetakeOrMakeup(grade) {
  const combined = `${grade?.assessmentType || ""} ${grade?.studyMode || ""} ${grade?.scoreNote || ""} ${grade?.note || ""}`;
  return /补考|重修|缓考/.test(combined);
}

function isRetake(grade) {
  const combined = `${grade?.assessmentType || ""} ${grade?.studyMode || ""} ${grade?.scoreNote || ""} ${grade?.note || ""}`;
  return /重修/.test(combined);
}

function pickPreferredGradeEntry(entries, preferPredicate) {
  let best = entries[0];
  for (const candidate of entries.slice(1)) {
    const bestGpa = Number.isFinite(best.grade.gpa) ? best.grade.gpa : -1;
    const candGpa = Number.isFinite(candidate.grade.gpa)
      ? candidate.grade.gpa
      : -1;
    if (candGpa > bestGpa) {
      best = candidate;
      continue;
    }
    if (candGpa === bestGpa) {
      const bestTerm = Number(best.grade.termSortKey) || 0;
      const candTerm = Number(candidate.grade.termSortKey) || 0;
      if (
        candTerm > bestTerm ||
        (candTerm === bestTerm &&
          preferPredicate(candidate.grade) &&
          !preferPredicate(best.grade))
      ) {
        best = candidate;
      }
    }
  }
  return best;
}

function selectActiveGradesForGpa(grades) {
  const list = grades || [];
  const supersededIndexes = new Set();
  const byTermCourse = new Map();
  list.forEach((grade, index) => {
    if (!isGradeEffective(grade)) return;
    const key = `${grade.termCode || grade.termName}::${grade.course}`;
    if (!byTermCourse.has(key)) byTermCourse.set(key, []);
    byTermCourse.get(key).push({ grade, index });
  });
  for (const entries of byTermCourse.values()) {
    if (entries.length < 2) continue;
    if (!entries.some((entry) => isRetakeOrMakeup(entry.grade))) continue;
    const best = pickPreferredGradeEntry(entries, isRetakeOrMakeup);
    for (const entry of entries) {
      if (entry.index !== best.index) supersededIndexes.add(entry.index);
    }
  }

  // Cross-term retakes ("重修") supersede earlier attempts of the same course & credit
  // without merging normal multi-term courses such as 大学体育.
  const byCourseCredit = new Map();
  list.forEach((grade, index) => {
    if (supersededIndexes.has(index) || !isGradeEffective(grade)) return;
    const creditKey = Number.isFinite(grade.credit) ? String(grade.credit) : "";
    const key = `${grade.course}::${creditKey}`;
    if (!byCourseCredit.has(key)) byCourseCredit.set(key, []);
    byCourseCredit.get(key).push({ grade, index });
  });
  for (const entries of byCourseCredit.values()) {
    if (entries.length < 2) continue;
    if (!entries.some((entry) => isRetake(entry.grade))) continue;
    const best = pickPreferredGradeEntry(entries, isRetake);
    for (const entry of entries) {
      if (entry.index !== best.index) supersededIndexes.add(entry.index);
    }
  }
  return { list, supersededIndexes };
}

function isGradeEffective(grade) {
  const flag = cleanGradeText(grade?.effective).toLowerCase();
  return flag !== "0" && flag !== "false" && flag !== "否";
}

export function gradesTowardGpa(grade) {
  return (
    isGradeEffective(grade) &&
    Number.isFinite(grade?.gpa) &&
    Number.isFinite(grade?.credit) &&
    grade.credit > 0 &&
    grade.gpa >= 0
  );
}

export function calculateWeightedGpa(grades) {
  let weightedPoints = 0;
  let credits = 0;
  let includedCount = 0;
  const { list, supersededIndexes } = selectActiveGradesForGpa(grades);

  list.forEach((grade, index) => {
    if (supersededIndexes.has(index) || !gradesTowardGpa(grade)) return;
    weightedPoints += grade.gpa * grade.credit;
    credits += grade.credit;
    includedCount += 1;
  });

  return {
    gpa: credits > 0 ? weightedPoints / credits : null,
    credits,
    includedCount,
    excludedCount: list.length - includedCount,
  };
}

function positiveCreditTotal(grades) {
  const { list, supersededIndexes } = selectActiveGradesForGpa(grades);
  return list.reduce(
    (sum, grade, index) =>
      sum +
      (!supersededIndexes.has(index) &&
      isGradeEffective(grade) &&
      Number.isFinite(grade?.credit) &&
      grade.credit > 0
        ? grade.credit
        : 0),
    0,
  );
}

export function groupGradesBySemester(grades) {
  const groups = new Map();
  for (const grade of grades || []) {
    const key = grade.termCode || grade.termName || "未标注学期";
    if (!groups.has(key)) {
      groups.set(key, {
        key,
        code: grade.termCode || "",
        name: grade.termName || "学期未标注",
        label: grade.termLabel || "学期",
        sortKey: Number(grade.termSortKey) || 0,
        grades: [],
      });
    }
    groups.get(key).grades.push(grade);
  }

  return [...groups.values()]
    .sort((left, right) => {
      if (left.sortKey !== right.sortKey) return right.sortKey - left.sortKey;
      return right.name.localeCompare(left.name, "zh-CN");
    })
    .map((group) => ({
      ...group,
      ...calculateWeightedGpa(group.grades),
      courseCount: group.grades.length,
      totalCredits: positiveCreditTotal(group.grades),
    }));
}

export function gradeNature(grade) {
  const primary = cleanGradeText(grade?.studyMode);
  const combined = `${primary} ${cleanGradeText(grade?.courseCategory)} ${cleanGradeText(grade?.courseType)}`;
  if (/必修/.test(primary) || (!primary && /必修/.test(combined))) {
    return "required";
  }
  if (/选修|任选|限选|公选/.test(primary) || (!primary && /选修|任选|限选|公选/.test(combined))) {
    return "elective";
  }
  return "other";
}

export function filterGradesByNature(grades, mode = "all") {
  const list = Array.isArray(grades) ? grades : [];
  if (mode !== "required" && mode !== "elective") return list;
  return list.filter((item) => gradeNature(item) === mode);
}

export function summarizeGradeData(grades) {
  const semesters = groupGradesBySemester(grades);
  const list = grades || [];
  const detailCount = list.filter(
    (item) => Array.isArray(item?.splits) && item.splits.length > 0,
  ).length;
  return {
    semesters,
    semesterCount: semesters.length,
    courseCount: list.length,
    detailCount,
    cumulative: calculateWeightedGpa(grades),
  };
}

export function parseGradeResponse(text) {
  let payload;
  try {
    payload = JSON.parse(String(text || "").replace(/^\uFEFF/, "").trim());
  } catch {
    throw new Error("成绩接口返回了无法识别的数据格式");
  }

  const rows = Array.isArray(payload)
    ? payload
    : Array.isArray(payload?.rows)
      ? payload.rows
      : Array.isArray(payload?.data?.rows)
        ? payload.data.rows
        : Array.isArray(payload?.data)
          ? payload.data
          : null;
  if (!rows) {
    const message = cleanGradeText(payload?.message || payload?.msg);
    throw new Error(message || "成绩接口返回了无法识别的数据格式");
  }

  const rawTotalField = payload?.total ?? payload?.data?.total;
  const rawTotal =
    rawTotalField === "" || rawTotalField === null || rawTotalField === undefined
      ? Number.NaN
      : Number(rawTotalField);
  const total =
    Number.isFinite(rawTotal) && rawTotal >= 0 ? rawTotal : rows.length;
  return {
    grades: normalizeGrades(rows),
    total,
  };
}

export function formatGradeGpa(value) {
  return Number.isFinite(value) ? Number(value).toFixed(3) : "—";
}

export function formatGradeCredit(value) {
  if (!Number.isFinite(value)) return "—";
  const rounded = Math.round(Number(value) * 100) / 100;
  return String(rounded);
}
