import { escapeHtml } from "./schedule.js";
import {
  filterGradesByNature,
  formatGradeCredit,
  formatGradeGpa,
  gradesTowardGpa,
  summarizeGradeData,
} from "./grades.js";
import { elements, state, updateSyncButton } from "./app-core.js";

let selectedTermKey = "";
let selectedChipIndex = 0;
let pendingSlideDirection = 0;
let selectedSortMode = "default";
let selectedNatureFilter = "all";
let latestSemesters = [];
let listenersBound = false;

function natureFilterLabel(mode = selectedNatureFilter) {
  if (mode === "required") return "必修";
  if (mode === "elective") return "选修";
  return "";
}

function shortTermChipLabel(semester) {
  const code = String(semester?.code || "");
  if (/^\d{6}$/.test(code)) {
    const year = Number(code.slice(0, 4));
    const term = code.slice(4);
    if (term === "01") return `${year}秋`;
    if (term === "02") return `${year + 1}春`;
    if (term === "03") return `${year + 1}夏`;
  }
  return semester?.label || semester?.name || "学期";
}

function isHighScore(grade) {
  const raw = String(grade?.score || "").trim();
  if (/优秀|优|A\+?/i.test(raw)) return true;
  const num = Number(raw);
  return Number.isFinite(num) && num >= 90;
}

function sortableScoreValue(grade) {
  const raw = String(grade?.score || "").trim();
  const num = Number(raw);
  if (raw && Number.isFinite(num)) return num;
  if (Number.isFinite(grade?.gpa)) {
    return grade.gpa * 10 + 50;
  }
  if (/优秀|优/.test(raw)) return 95;
  if (/良好|良/.test(raw)) return 85;
  if (/中等|中/.test(raw)) return 75;
  if (/及格|合格|通过/.test(raw)) return 65;
  if (/不及格|不合格|未通过|缺考/.test(raw)) return 0;
  return -1;
}

function sortSemesterGrades(grades, mode) {
  const list = Array.isArray(grades) ? [...grades] : [];
  if (mode !== "desc" && mode !== "asc") return list;
  const dir = mode === "desc" ? -1 : 1;
  return list.sort((left, right) => {
    const scoreDiff = sortableScoreValue(left) - sortableScoreValue(right);
    if (scoreDiff !== 0) return scoreDiff * dir;
    const leftGpa = Number.isFinite(left?.gpa) ? left.gpa : -1;
    const rightGpa = Number.isFinite(right?.gpa) ? right.gpa : -1;
    if (leftGpa !== rightGpa) return (leftGpa - rightGpa) * dir;
    return String(left?.course || "").localeCompare(String(right?.course || ""), "zh-CN");
  });
}

function formatPublishDate(raw) {
  const text = String(raw || "").trim();
  if (!text) return "";
  const match = text.match(/^\d{4}-\d{2}-\d{2}/);
  return match ? match[0] : text;
}

function computeSplitBarPercents(splits) {
  const totalRatio = splits.reduce(
    (sum, item) => sum + (Number.isFinite(item.ratio) && item.ratio > 0 ? item.ratio : 0),
    0,
  );
  if (totalRatio > 0) {
    return splits.map((item) =>
      Number.isFinite(item.ratio) && item.ratio > 0
        ? Math.max(4, Math.round((item.ratio / totalRatio) * 100))
        : 0,
    );
  }
  const even = Math.max(10, Math.round(100 / Math.max(1, splits.length)));
  return splits.map(() => even);
}

export function gradeCourseMarkup(grade) {
  const counted = gradesTowardGpa(grade);
  const metadata = [
    grade.creditText ? `${grade.creditText} 学分` : "",
    grade.hours ? `${grade.hours} 学时` : "",
    grade.studyMode,
    grade.courseCategory,
    grade.courseType,
  ].filter((value, index, values) => value && values.indexOf(value) === index);
  const sourceNote =
    grade.scoreSource === "estimated"
      ? "总评按分项占比推算"
      : grade.scoreSource === "apply"
        ? "来自查卷明细"
        : "";
  const notes = [
    sourceNote,
    grade.assessmentType,
    grade.gradeMethod,
    grade.scoreNote,
    grade.note,
  ].filter((value, index, values) => value && values.indexOf(value) === index);

  const splits = Array.isArray(grade.splits) ? grade.splits : [];
  const hasSplits = splits.length > 0;
  const barPercents = hasSplits ? computeSplitBarPercents(splits) : [];
  const publishedDate = formatPublishDate(grade.publishedAt);
  const highClass = isHighScore(grade) ? " is-high" : "";

  return `<article class="grade-course${hasSplits ? " has-splits" : ""}"${hasSplits ? ' data-grade-toggle="1"' : ""}>
    <div class="grade-course-top">
      <div class="grade-course-main">
        <h4>${escapeHtml(grade.course)}</h4>
        ${
          metadata.length
            ? `<div class="grade-course-meta">${metadata
                .map((value) => `<span>${escapeHtml(value)}</span>`)
                .join("")}</div>`
            : ""
        }
        ${
          !hasSplits && notes.length
            ? `<p class="grade-course-note">${escapeHtml(notes.join(" · "))}</p>`
            : ""
        }
      </div>
      <div class="grade-course-result">
        <strong class="grade-score-value${highClass}">${escapeHtml(grade.score || "—")}</strong>
        <span class="grade-gpa-value${counted ? "" : " excluded"}">
          ${
            counted
              ? `${grade.gpaEstimated ? "参考绩点" : "绩点"} ${escapeHtml(grade.gpaText || formatGradeGpa(grade.gpa))}`
              : "未计入 GPA"
          }
        </span>
      </div>
    </div>
    ${
      hasSplits
        ? `<div class="grade-split-preview">
            ${splits
              .map(
                (item) =>
                  `<span class="grade-split-chip${item.key === "final" ? " is-final" : ""}">${escapeHtml(item.label)} ${escapeHtml(item.score)}</span>`,
              )
              .join("")}
            <span class="grade-expand-hint">占比 <span class="grade-expand-chevron" aria-hidden="true">▾</span></span>
          </div>
          <div class="grade-split-drawer">
            <div class="grade-split-drawer-inner">
              <div class="grade-split-detail">
                <div class="grade-ratio-bar" aria-hidden="true">
                  ${splits
                    .map(
                      (item, idx) =>
                        `<div class="grade-ratio-seg seg-${escapeHtml(item.key)}" data-ratio="${barPercents[idx]}"></div>`,
                    )
                    .join("")}
                </div>
                <div class="grade-split-grid">
                  ${splits
                    .map(
                      (item) => `<div class="grade-split-tile">
                        <div class="grade-split-tile-label">
                          <span class="grade-split-dot dot-${escapeHtml(item.key)}"></span>
                          <span>${escapeHtml(item.label)}</span>
                        </div>
                        <div class="grade-split-tile-val">
                          <span>${escapeHtml(item.score)}</span>
                          ${item.ratio != null ? `<small class="grade-split-tile-pct">${escapeHtml(String(item.ratio))}%</small>` : ""}
                        </div>
                      </div>`,
                    )
                    .join("")}
                </div>
                <div class="grade-split-foot">
                  ${grade.teacher ? `<span>录入教师：${escapeHtml(grade.teacher)}</span>` : ""}
                  ${publishedDate ? `<span>出分：${escapeHtml(publishedDate)}</span>` : ""}
                  ${notes.length ? `<span>${escapeHtml(notes.join(" · "))}</span>` : ""}
                </div>
              </div>
            </div>
          </div>`
        : ""
    }
  </article>`;
}

export function semesterMarkup(semester, index) {
  const gpaText = Number.isFinite(semester.gpa)
    ? formatGradeGpa(semester.gpa)
    : semester.courseCount === 0
      ? "—"
      : "未形成";
  const filterTag = natureFilterLabel();
  const gpaTitle = filterTag ? `学期${filterTag} GPA` : "学期 GPA";
  const meta =
    semester.courseCount > 0
      ? [
          `${semester.courseCount} 门${filterTag}课程`,
          `${formatGradeCredit(semester.totalCredits)} 总学分`,
          `${semester.includedCount} 门计入 · ${formatGradeCredit(semester.credits)} 学分参与加权`,
          semester.excludedCount > 0 ? `${semester.excludedCount} 门未计入` : "",
        ].filter(Boolean)
      : [`本学期暂无${filterTag}课程`];
  const orderedGrades = sortSemesterGrades(semester.grades, selectedSortMode);

  return `<section class="grade-semester grade-semester-direct" data-term-index="${index}">
    <div class="grade-term-header grade-term-header-direct">
      <div>
        <p>${escapeHtml(semester.label)}</p>
        <h3>${escapeHtml(semester.name)}</h3>
      </div>
      <div class="grade-term-gpa-pill">
        <span>${escapeHtml(gpaTitle)}</span>
        <strong>${gpaText}</strong>
      </div>
    </div>
    <div class="grade-term-toolbar">
      <div class="grade-term-meta">
        ${meta.map((value) => `<span>${escapeHtml(value)}</span>`).join("")}
      </div>
      <div class="grade-sort-bar">
        <span class="grade-sort-label">排序</span>
        <div class="grade-sort-seg" role="group" aria-label="学期内课程排序">
          <button class="grade-sort-btn${selectedSortMode === "default" ? " is-active" : ""}" type="button" data-grade-sort="default">默认</button>
          <button class="grade-sort-btn${selectedSortMode === "desc" ? " is-active" : ""}" type="button" data-grade-sort="desc">高→低</button>
          <button class="grade-sort-btn${selectedSortMode === "asc" ? " is-active" : ""}" type="button" data-grade-sort="asc">低→高</button>
        </div>
      </div>
    </div>
    <div class="grade-course-list">
      ${
        orderedGrades.length
          ? orderedGrades.map(gradeCourseMarkup).join("")
          : `<p class="grade-filter-empty">本学期没有${escapeHtml(filterTag)}课程成绩记录</p>`
      }
    </div>
  </section>`;
}

function applyRatioBarWidths(root) {
  if (!root) return;
  for (const seg of root.querySelectorAll(".grade-ratio-seg[data-ratio]")) {
    const pct = Number(seg.dataset.ratio);
    if (Number.isFinite(pct) && pct > 0) {
      seg.style.width = `${pct}%`;
    }
  }
}

function updateActiveCourseListInPlace() {
  const semester =
    latestSemesters.find((item) => item.key === selectedTermKey) ||
    latestSemesters[0] ||
    null;
  const listEl = elements.gradeSemesterList?.querySelector(".grade-course-list");
  if (!semester || !listEl) {
    renderGrades();
    return;
  }
  const orderedGrades = sortSemesterGrades(semester.grades, selectedSortMode);
  const filterTag = natureFilterLabel();
  listEl.innerHTML = orderedGrades.length
    ? orderedGrades.map(gradeCourseMarkup).join("")
    : `<p class="grade-filter-empty">本学期没有${escapeHtml(filterTag)}课程成绩记录</p>`;
  applyRatioBarWidths(listEl);
  for (const btn of elements.gradeSemesterList.querySelectorAll("[data-grade-sort]")) {
    btn.classList.toggle("is-active", btn.dataset.gradeSort === selectedSortMode);
  }
}

function stepSemesterBy(delta) {
  if (!latestSemesters.length) return;
  const currentIdx = Math.max(
    0,
    latestSemesters.findIndex((item) => item.key === selectedTermKey),
  );
  const nextIdx = currentIdx + delta;
  if (nextIdx < 0 || nextIdx >= latestSemesters.length) return;
  selectedTermKey = latestSemesters[nextIdx].key;
  selectedChipIndex = nextIdx;
  pendingSlideDirection = delta > 0 ? 1 : -1;
  renderGrades();
}

function bindGradeViewListeners() {
  if (listenersBound) return;
  listenersBound = true;

  elements.gradeNatureFilter?.addEventListener("click", (event) => {
    const btn = event.target.closest("[data-grade-nature]");
    if (!btn) return;
    const nextNature = btn.dataset.gradeNature || "all";
    if (nextNature === selectedNatureFilter) return;
    selectedNatureFilter = nextNature;
    renderGrades();
  });

  elements.gradeTermChips?.addEventListener("click", (event) => {
    const chip = event.target.closest("[data-term-key]");
    if (!chip) return;
    const nextKey = chip.dataset.termKey || "";
    const chips = Array.from(elements.gradeTermChips.querySelectorAll("[data-term-key]"));
    const nextIndex = chips.indexOf(chip);
    if (!nextKey || nextKey === selectedTermKey) return;
    const direction = nextIndex > selectedChipIndex ? 1 : -1;
    selectedTermKey = nextKey;
    selectedChipIndex = Math.max(0, nextIndex);
    pendingSlideDirection = direction;
    renderGrades();
  });

  elements.gradeSemesterList?.addEventListener("click", (event) => {
    const sortBtn = event.target.closest("[data-grade-sort]");
    if (sortBtn) {
      const nextSort = sortBtn.dataset.gradeSort || "default";
      if (nextSort !== selectedSortMode) {
        selectedSortMode = nextSort;
        updateActiveCourseListInPlace();
      }
      return;
    }
    const card = event.target.closest('[data-grade-toggle="1"]');
    if (!card) return;
    card.classList.toggle("is-open");
  });

  const viewport = elements.gradeSemesterViewport || elements.gradeSemesterList;
  if (viewport) {
    let touchStartX = 0;
    let touchStartY = 0;
    let touchStartAt = 0;
    let touchTracking = false;

    viewport.addEventListener(
      "touchstart",
      (event) => {
        if (event.touches.length !== 1) {
          touchTracking = false;
          return;
        }
        if (event.target.closest("button")) {
          touchTracking = false;
          return;
        }
        const touch = event.touches[0];
        touchStartX = touch.clientX;
        touchStartY = touch.clientY;
        touchStartAt = Date.now();
        touchTracking = true;
      },
      { passive: true },
    );

    viewport.addEventListener(
      "touchcancel",
      () => {
        touchTracking = false;
      },
      { passive: true },
    );

    viewport.addEventListener(
      "touchend",
      (event) => {
        if (!touchTracking || !event.changedTouches.length) return;
        touchTracking = false;
        const touch = event.changedTouches[0];
        const dx = touch.clientX - touchStartX;
        const dy = touch.clientY - touchStartY;
        const elapsed = Date.now() - touchStartAt;
        if (elapsed > 900) return;
        if (Math.abs(dx) >= 48 && Math.abs(dx) > Math.abs(dy) * 1.3) {
          stepSemesterBy(dx < 0 ? 1 : -1);
        }
      },
      { passive: true },
    );
  }
}

function renderSemesterChips(semesters, { scrollActive = false } = {}) {
  if (!elements.gradeTermChips) return;
  if (!semesters.length) {
    elements.gradeTermNavCard?.classList.add("hidden");
    elements.gradeTermChips.classList.add("hidden");
    elements.gradeTermChips.innerHTML = "";
    selectedTermKey = "";
    selectedChipIndex = 0;
    return;
  }

  const validKeys = new Set(semesters.map((s) => s.key));
  if (!selectedTermKey || !validKeys.has(selectedTermKey)) {
    selectedTermKey = semesters[0].key;
    selectedChipIndex = 0;
  }

  const chips = semesters.map((semester) => ({
    key: semester.key,
    label: shortTermChipLabel(semester),
  }));
  selectedChipIndex = Math.max(
    0,
    chips.findIndex((item) => item.key === selectedTermKey),
  );

  elements.gradeTermNavCard?.classList.remove("hidden");
  elements.gradeTermChips.classList.remove("hidden");
  elements.gradeTermChips.innerHTML = chips
    .map(
      (item) =>
        `<button class="grade-term-chip${item.key === selectedTermKey ? " is-active" : ""}" type="button" role="tab" aria-selected="${item.key === selectedTermKey ? "true" : "false"}" data-term-key="${escapeHtml(item.key)}">${escapeHtml(item.label)}</button>`,
    )
    .join("");
  if (scrollActive) {
    const activeChip = elements.gradeTermChips.querySelector(".grade-term-chip.is-active");
    if (activeChip && typeof activeChip.scrollIntoView === "function") {
      activeChip.scrollIntoView({ behavior: "smooth", inline: "nearest", block: "nearest" });
    }
  }
}

export function renderGrades() {
  if (state.view !== "grades") return;
  const slideDirection = pendingSlideDirection;
  pendingSlideDirection = 0;
  bindGradeViewListeners();

  const allSummary = summarizeGradeData(state.grades);
  const filteredGrades = filterGradesByNature(state.grades, selectedNatureFilter);
  const summary = summarizeGradeData(filteredGrades);
  const filterTag = natureFilterLabel();
  const connected =
    state.authenticated ||
    state.gradeAuthenticated ||
    state.officialExams.length > 0 ||
    state.schoolCourses.length > 0;
  const loginError = /登录|认证|会话/.test(state.gradeError);
  const hasGpa = Number.isFinite(summary.cumulative.gpa);

  if (elements.gradeHeroKicker) {
    elements.gradeHeroKicker.textContent = filterTag
      ? `累计加权平均绩点（${filterTag}）`
      : "累计加权平均绩点（GPA）";
  }
  if (elements.gradeNatureFilter) {
    elements.gradeNatureFilter.classList.toggle("hidden", !state.grades.length);
    const natureIndex =
      selectedNatureFilter === "required"
        ? 1
        : selectedNatureFilter === "elective"
          ? 2
          : 0;
    elements.gradeNatureFilter.style.setProperty("--nature-index", String(natureIndex));
    for (const btn of elements.gradeNatureFilter.querySelectorAll("[data-grade-nature]")) {
      const active = btn.dataset.gradeNature === selectedNatureFilter;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-selected", active ? "true" : "false");
    }
  }

  elements.gradeCumulativeGpa.textContent = hasGpa
    ? formatGradeGpa(summary.cumulative.gpa)
    : "—";
  if (elements.gradeStatCredits) {
    elements.gradeStatCredits.textContent = hasGpa
      ? formatGradeCredit(summary.cumulative.credits)
      : "—";
  }
  if (elements.gradeStatCourses) {
    elements.gradeStatCourses.textContent = `${summary.courseCount} 门`;
  }
  if (elements.gradeStatDetails) {
    elements.gradeStatDetails.textContent = `${summary.detailCount} 门`;
  }

  if (hasGpa) {
    elements.gradeCumulativeDetail.textContent =
      `${summary.cumulative.includedCount} 门${filterTag}课程 · ` +
      `${formatGradeCredit(summary.cumulative.credits)} 学分参与加权`;
  } else if (state.gradeHasSynced) {
    elements.gradeCumulativeDetail.textContent =
      state.grades.length > 0
        ? filterTag && !filteredGrades.length
          ? `当前成绩单中没有${filterTag}课程记录`
          : "已有成绩记录，但接口没有返回可计算的数值绩点"
        : "学校当前没有返回成绩记录";
  } else {
    elements.gradeCumulativeDetail.textContent =
      "同步后按学校返回的课程绩点与学分计算";
  }

  elements.gradeCount.textContent = state.gradeHasSynced
    ? `${allSummary.semesterCount} 个学期 · ${summary.courseCount} 门${filterTag}课程`
    : "尚未同步";
  elements.gradeLastSync.textContent = state.gradeFetchedAt
    ? `最近同步：${new Date(state.gradeFetchedAt).toLocaleString("zh-CN")}`
    : "还没有成绩数据";

  let statusText = "";
  if (state.gradeError) {
    statusText = state.gradeError;
  } else if (state.gradeSyncing) {
    statusText = state.gradeHasSynced ? "正在刷新全学期成绩…" : "正在读取全学期成绩…";
  } else if (!connected) {
    statusText = "连接学校教务后查看各学期课程成绩、平时/卷面分与平均绩点。";
  } else if (!state.gradeHasSynced) {
    statusText = "尚未同步成绩，正在等待学校数据。";
  } else if (!state.grades.length) {
    statusText = "学校没有返回任何成绩记录。";
  } else if (!hasGpa && !filterTag) {
    statusText = "成绩记录已同步，但暂无同时含数值绩点和学分的课程。";
  }

  elements.gradeState.textContent = statusText;
  elements.gradeState.classList.toggle("hidden", !statusText);
  elements.gradeState.classList.toggle("is-error", Boolean(state.gradeError));
  elements.gradeLogin.classList.toggle("hidden", connected && !loginError);
  elements.gradeLogin.textContent = loginError ? "重新登录学校教务" : "连接学校教务";
  elements.gradeRefresh.disabled = state.gradeSyncing || !connected;

  const filteredByKey = new Map(summary.semesters.map((item) => [item.key, item]));
  const mergedSemesters = allSummary.semesters.map((base) => {
    const matched = filteredByKey.get(base.key);
    if (matched) return matched;
    return {
      ...base,
      grades: [],
      courseCount: 0,
      totalCredits: 0,
      includedCount: 0,
      excludedCount: 0,
      credits: 0,
      gpa: null,
    };
  });

  latestSemesters = mergedSemesters;
  renderSemesterChips(mergedSemesters, { scrollActive: slideDirection !== 0 });

  const activeSemester =
    mergedSemesters.find((semester) => semester.key === selectedTermKey) ||
    mergedSemesters[0] ||
    null;

  elements.gradeSemesterList.classList.remove("slide-from-right", "slide-from-left");
  if (slideDirection !== 0) {
    void elements.gradeSemesterList.offsetWidth;
    elements.gradeSemesterList.classList.add(
      slideDirection > 0 ? "slide-from-right" : "slide-from-left",
    );
  }

  elements.gradeSemesterList.innerHTML = activeSemester
    ? semesterMarkup(activeSemester, 0)
    : "";

  for (const item of elements.gradeSemesterList.querySelectorAll("[data-term-index]")) {
    item.style.setProperty("--term-index", item.dataset.termIndex);
  }
  applyRatioBarWidths(elements.gradeSemesterList);
  updateSyncButton();
}
