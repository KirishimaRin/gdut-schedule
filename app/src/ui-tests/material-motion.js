(() => {
  const motionQuery = window.matchMedia("(prefers-reduced-motion: reduce)");
  const pressSelector =
    "button:not(.picker-choice):not(.picker-trigger):not(.calendar-day):not(.time-choice):not(.time-quick-chip), .week-chip";
  const pageCardSelector = [
    ".hero-schedule",
    ".week-navigator",
    ".timetable-card",
    ".calendar-export",
    ".exam-hero",
    ".schedule-sub-tabs",
    ".exam-meta",
    ".exam-group-heading",
    ".task-group-head",
    ".grade-meta",
    ".personalize-hero",
    ".exam-card",
    ".task-card",
    ".grade-hero",
    ".grade-term-nav-card",
    ".grade-rule-note",
    ".grade-semester",
    ".custom-hero",
    ".local-rule-note",
    ".custom-course-card",
    ".hidden-school-item",
    ".profile-card",
    ".settings-card",
    ".today-banner",
  ].join(",");

  function setPressOrigin(event) {
    if (motionQuery.matches) return;
    const control = event.target.closest(pressSelector);
    if (!control) return;
    const rect = control.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    const x = Math.min(100, Math.max(0, ((event.clientX - rect.left) / rect.width) * 100));
    const y = Math.min(100, Math.max(0, ((event.clientY - rect.top) / rect.height) * 100));
    control.style.setProperty("--md-press-x", `${x}%`);
    control.style.setProperty("--md-press-y", `${y}%`);
  }

  function animateOpenedTerm(event) {
    if (!event.target.matches(".grade-semester") || !event.target.open) return;
    if (motionQuery.matches) return;
    const content = [...event.target.children].filter(
      (child) => child.tagName !== "SUMMARY",
    );
    for (const [index, element] of content.entries()) {
      const animation = element.animate(
        [
          { opacity: 0, transform: "translateY(10px)" },
          { opacity: 1, transform: "translateY(0)" },
        ],
        {
          duration: 240,
          delay: Math.min(index * 28, 84),
          easing: "cubic-bezier(0.05, 0.7, 0.1, 1)",
          fill: "both",
        },
      );
      animation.addEventListener("finish", () => animation.cancel(), { once: true });
    }
  }

  const pageRiseTimers = new WeakMap();

  function startPageRise(panel, direction) {
    if (!panel || motionQuery.matches) {
      if (panel && direction) panel.classList.add(direction);
      return;
    }
    const prevTimer = pageRiseTimers.get(panel);
    if (prevTimer) {
      window.clearTimeout(prevTimer);
      pageRiseTimers.delete(panel);
    }
    const candidates = [...panel.querySelectorAll(pageCardSelector)].filter(
      (element) => !element.closest(".hidden"),
    );
    const measured = candidates
      .map((element) => ({ element, rect: element.getBoundingClientRect() }))
      .filter(({ rect }) => rect.width > 0 && rect.height > 0);
    measured.sort((left, right) => {
      return (
        left.rect.top - right.rect.top ||
        left.rect.left - right.rect.left ||
        (left.element.compareDocumentPosition(right.element) &
          Node.DOCUMENT_POSITION_FOLLOWING
          ? -1
          : 1)
      );
    });
    panel.classList.add("md-nav-settled");
    panel.classList.remove("md-nav-forward", "md-nav-backward");
    const topbar = document.querySelector(".topbar");
    if (topbar) topbar.classList.remove("md-page-rise");
    for (const [index, { element }] of measured.entries()) {
      const cappedOrder = Math.min(index * 0.45, 2);
      element.style.setProperty("--md-card-order", cappedOrder.toFixed(2));
    }
    requestAnimationFrame(() => {
      panel.classList.remove("md-nav-settled");
      panel.classList.add(direction);
      if (topbar) topbar.classList.add("md-page-rise");
      const clearTimer = window.setTimeout(() => {
        panel.classList.add("md-nav-settled");
        panel.classList.remove("md-nav-forward", "md-nav-backward");
        if (topbar) topbar.classList.remove("md-page-rise");
        pageRiseTimers.delete(panel);
      }, 560);
      pageRiseTimers.set(panel, clearTimer);
    });
  }

  document.addEventListener("toggle", animateOpenedTerm, true);
  document.addEventListener("pointerdown", setPressOrigin, {
    capture: true,
    passive: true,
  });
  document.documentElement.classList.add("md-motion-ready");
  window.startPageRise = startPageRise;
})();
