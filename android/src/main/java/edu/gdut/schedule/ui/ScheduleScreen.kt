package edu.gdut.schedule.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import edu.gdut.schedule.domain.CourseOccurrence
import edu.gdut.schedule.domain.CustomCourseRule
import edu.gdut.schedule.domain.ExamDomain
import edu.gdut.schedule.domain.ExamRecord
import edu.gdut.schedule.domain.ScheduleDomain
import edu.gdut.schedule.domain.TaskDomain
import edu.gdut.schedule.domain.WeekendMode
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioBottomSheet
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioSheetToolbarButton
import io.github.neoruaa.glasmio.ui.GlasmioSheetTopToolbar
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import java.time.LocalTime

private data class CoursePaletteEntry(
    val bgLight: Color,
    val bgDark: Color,
    val accentLight: Color,
    val accentDark: Color,
    val textLight: Color,
    val textDark: Color,
)

// Upgraded translucent Morandi + Apple candy palette with dedicated left accent bar colors
private val COURSE_PALETTE = listOf(
    CoursePaletteEntry(Color(0xE8DBEAFE), Color(0xCC1D3B66), Color(0xFF2563EB), Color(0xFF60A5FA), Color(0xFF0F3B82), Color(0xFFDBEAFE)),
    CoursePaletteEntry(Color(0xE8CCFBF1), Color(0xCC114B46), Color(0xFF0D9488), Color(0xFF2DD4BF), Color(0xFF115E59), Color(0xFFCCFBF1)),
    CoursePaletteEntry(Color(0xE8FEF3C7), Color(0xCC5E3B10), Color(0xFFD97706), Color(0xFFFBBF24), Color(0xFF78350F), Color(0xFFFEF3C7)),
    CoursePaletteEntry(Color(0xE8EDE9FE), Color(0xCC3F246B), Color(0xFF7C3AED), Color(0xFFA78BFA), Color(0xFF4C1D95), Color(0xFFEDE9FE)),
    CoursePaletteEntry(Color(0xE8FCE7F3), Color(0xCC611D42), Color(0xFFDB2777), Color(0xFFF472B6), Color(0xFF831843), Color(0xFFFCE7F3)),
    CoursePaletteEntry(Color(0xE8DCFCE7), Color(0xCC164E30), Color(0xFF16A34A), Color(0xFF4ADE80), Color(0xFF14532D), Color(0xFFDCFCE7)),
)

private val EXAM_OVERLAY_LIGHT = Color(0xEB0B57D0)
private val EXAM_OVERLAY_DARK = Color(0xEB2563EB)

private val QUICK_PERIOD_PRESETS = listOf(
    "1-2节" to (1 to 2),
    "3-4节" to (3 to 4),
    "5节" to (5 to 5),
    "6-7节" to (6 to 7),
    "8-9节" to (8 to 9),
    "10-12节" to (10 to 12),
)

private fun defaultBlockForPeriod(period: Int): Pair<Int, Int> = when (period) {
    1, 2 -> 1 to 2
    3, 4 -> 3 to 4
    5 -> 5 to 5
    6, 7 -> 6 to 7
    8, 9 -> 8 to 9
    else -> 10 to 12
}

private enum class CustomSheetPage { LIST, FORM }
private enum class CourseDetailPage { INFO, RESCHEDULE }

private data class PrefilledSlot(val dateKey: String, val startPeriod: Int, val endPeriod: Int)

private data class TodayCourseStatus(
    val course: CourseOccurrence,
    val ongoing: Boolean,
    val label: String,
)

@Composable
fun ScheduleScreen(
    uiState: AppUiState,
    contentPadding: PaddingValues,
    scrollState: ScrollState,
    onRefresh: () -> Unit,
    onLogin: () -> Unit,
    onSelectWeek: (Int) -> Unit,
    onSwitchSemester: (String) -> Unit,
    onSetWeekendMode: (WeekendMode) -> Unit,
    onHideSchoolCourse: (CourseOccurrence) -> Unit,
    onSaveCustomRule: (CustomCourseRule) -> Unit,
    onDeleteCustomRule: (String) -> Unit,
    onExcludeCustomDate: (String, String) -> Unit,
    onRescheduleCourse: (CourseOccurrence, String, Int, Int, String, String) -> Unit,
    onRestoreHidden: (String) -> Unit,
    onRestoreAllHidden: () -> Unit,
    onOpenExamsTab: () -> Unit,
    onOpenTasksTab: () -> Unit,
    onCopyText: (String, String) -> Unit,
) {
    val colors = GlasmioTheme.colors
    val isDark = colors.isDark
    val uiOpacity = uiState.store.backgroundSettings.uiOpacity
    val hasCustomBg = uiState.hasCustomBackground
    val haptics = LocalHapticFeedback.current
    val today = remember { LocalDate.now() }
    val todayKey = remember(today) { ScheduleDomain.localDateKey(today) }

    var nowMinuteOfDay by remember {
        val t = LocalTime.now()
        mutableIntStateOf(t.hour * 60 + t.minute)
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            val t = LocalTime.now()
            nowMinuteOfDay = t.hour * 60 + t.minute
        }
    }

    var activeCourseStack by remember { mutableStateOf<List<CourseOccurrence>>(emptyList()) }
    var activeCourseIdx by remember { mutableIntStateOf(0) }
    var courseDetailPage by remember { mutableStateOf(CourseDetailPage.INFO) }
    var activeExamSheet by remember { mutableStateOf<ExamRecord?>(null) }
    var showCustomManager by remember { mutableStateOf(false) }
    var customSheetPage by remember { mutableStateOf(CustomSheetPage.LIST) }
    var editingCustomRule by remember { mutableStateOf<CustomCourseRule?>(null) }
    var prefilledSlot by remember { mutableStateOf<PrefilledSlot?>(null) }
    var confirmHideCourse by remember { mutableStateOf<CourseOccurrence?>(null) }
    var showSemesterSheet by remember { mutableStateOf(false) }

    val weeks = uiState.availableWeeks.ifEmpty { (1..20).toList() }
    val initialPage = remember { weeks.indexOf(uiState.selectedWeek).coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { weeks.size })
    val latestLoaded by rememberUpdatedState(uiState.loaded)
    val latestSelectedWeek by rememberUpdatedState(uiState.selectedWeek)
    val latestWeeks by rememberUpdatedState(weeks)
    var isProgrammaticScroll by remember { mutableStateOf(false) }

    // 1) Sync ViewModel selectedWeek -> pager (instant snap on cold start or large jump, smooth animation on adjacent weeks)
    LaunchedEffect(uiState.loaded, uiState.selectedWeek, weeks) {
        if (!uiState.loaded) return@LaunchedEffect
        val targetIdx = weeks.indexOf(uiState.selectedWeek)
        if (targetIdx >= 0 && targetIdx != pagerState.currentPage) {
            isProgrammaticScroll = true
            try {
                if (kotlin.math.abs(targetIdx - pagerState.currentPage) <= 2) {
                    pagerState.animateScrollToPage(targetIdx)
                } else {
                    pagerState.scrollToPage(targetIdx)
                }
            } finally {
                isProgrammaticScroll = false
            }
        }
    }

    // 2) Sync ONLY user-driven pager swipes -> ViewModel (never echoes back mid-flight programmatic scrolls!)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress to pagerState.settledPage }
            .distinctUntilChanged()
            .collect { (scrolling, page) ->
                if (!scrolling && !isProgrammaticScroll && latestLoaded) {
                    val targetWeek = latestWeeks.getOrNull(page)
                    if (targetWeek != null && targetWeek != latestSelectedWeek) {
                        onSelectWeek(targetWeek)
                    }
                }
            }
    }

    val displayedWeek = weeks.getOrNull(pagerState.currentPage) ?: uiState.selectedWeek
    val headerMonday = remember(uiState.store.anchor, displayedWeek, uiState.store.semester) {
        ScheduleDomain.dateForWeekday(uiState.store.anchor, displayedWeek, 1)
            ?: ScheduleDomain.fallbackSemesterStartMonday(uiState.store.semester)
                .plusWeeks((displayedWeek - 1).toLong())
    }
    val headerDates = remember(headerMonday) { (0L..6L).map { headerMonday.plusDays(it) } }

    val coursesByWeek = remember(uiState.visibleCourses) {
        uiState.visibleCourses.groupBy { it.week }
    }

    val activeWeekCourses = coursesByWeek[displayedWeek].orEmpty()
    val hasWeekendForDisplayed = remember(activeWeekCourses, uiState.mergedExams, headerDates) {
        val satKey = ScheduleDomain.localDateKey(headerDates[5])
        val sunKey = ScheduleDomain.localDateKey(headerDates[6])
        activeWeekCourses.any { it.weekday >= 6 } ||
            uiState.mergedExams.any { it.date == satKey || it.date == sunKey }
    }
    val visibleDaysCount = when (uiState.store.weekendMode) {
        WeekendMode.SHOW -> 7
        WeekendMode.HIDE -> 5
        WeekendMode.AUTO -> if (hasWeekendForDisplayed) 7 else 5
    }

    val todayCourses = remember(uiState.visibleCourses, todayKey) {
        uiState.visibleCourses.filter { it.dateKey == todayKey }.sortedBy { it.startPeriod }
    }
    val todayExams = remember(uiState.mergedExams, todayKey) {
        uiState.mergedExams.filter { it.date == todayKey }
    }
    val todayTasks = remember(uiState.sortedTasks, todayKey) {
        uiState.sortedTasks.filter { !it.done && it.dueDate == todayKey }
    }

    val activeOrNextStatus = remember(todayCourses, nowMinuteOfDay) {
        resolveTodayCourseStatus(todayCourses, nowMinuteOfDay)
    }

    val weekStripState = rememberLazyListState()
    LaunchedEffect(uiState.loaded, displayedWeek, weeks) {
        if (!uiState.loaded) return@LaunchedEffect
        val idx = weeks.indexOf(displayedWeek)
        if (idx >= 0) {
            val target = (idx - 1).coerceAtLeast(0)
            if (kotlin.math.abs(target - weekStripState.firstVisibleItemIndex) > 4) {
                weekStripState.scrollToItem(target)
            } else {
                weekStripState.animateScrollToItem(target)
            }
        }
    }

    val headerShadow = if (hasCustomBg && isDark) {
        Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset(0f, 2f), blurRadius = 10f)
    } else null
    val subColor = if (hasCustomBg && isDark) Color.White.copy(alpha = 0.84f) else colors.secondaryContent

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(contentPadding)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header bar with wallpaper legibility shadow, semester switcher, live class status / back-to-week pill
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(ContinuousRoundedRectangle(8.dp))
                        .clickable { showSemesterSheet = true }
                        .padding(end = 4.dp, top = 2.dp, bottom = 2.dp),
                ) {
                    Text(
                        text = ScheduleDomain.semesterDisplayLabel(uiState.store.semester),
                        style = GlasmioTheme.typography.labelMedium.copy(shadow = headerShadow),
                        color = subColor,
                    )
                    SfIcon("chevron.down", "切换学期", size = 12.dp, tint = subColor)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "第 $displayedWeek 周",
                        style = GlasmioTheme.typography.headlineMedium.copy(shadow = headerShadow),
                        color = colors.content,
                        fontWeight = FontWeight.Bold,
                    )
                    if (displayedWeek != uiState.currentWeek) {
                        Box(
                            modifier = Modifier
                                .clip(ContinuousRoundedRectangle(999.dp))
                                .background(colors.accent.copy(alpha = 0.24f))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectWeek(uiState.currentWeek)
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "回第${uiState.currentWeek}周",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accent,
                            )
                        }
                    } else if (activeOrNextStatus != null) {
                        Box(
                            modifier = Modifier
                                .clip(ContinuousRoundedRectangle(999.dp))
                                .background(
                                    if (activeOrNextStatus.ongoing) Color(0x3838BDF8)
                                    else colors.accent.copy(alpha = 0.20f)
                                )
                                .clickable {
                                    activeCourseStack = listOf(activeOrNextStatus.course)
                                    activeCourseIdx = 0
                                    courseDetailPage = CourseDetailPage.INFO
                                }
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = activeOrNextStatus.label,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (activeOrNextStatus.ongoing && isDark) Color(0xFFBAE6FD) else colors.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                val dateRangeText = "${headerDates.first().monthValue}/${headerDates.first().dayOfMonth} – ${headerDates.last().monthValue}/${headerDates.last().dayOfMonth}"
                val todayHint = if (displayedWeek == uiState.currentWeek && todayCourses.isNotEmpty()) " · 今日 ${todayCourses.size} 节课" else ""
                Text(
                    text = "$dateRangeText$todayHint",
                    style = GlasmioTheme.typography.bodySmall.copy(shadow = headerShadow),
                    color = subColor,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlasmioIconButton(onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val next = when (uiState.store.weekendMode) {
                        WeekendMode.AUTO -> if (visibleDaysCount == 7) WeekendMode.HIDE else WeekendMode.SHOW
                        WeekendMode.SHOW -> WeekendMode.HIDE
                        WeekendMode.HIDE -> WeekendMode.SHOW
                    }
                    onSetWeekendMode(next)
                }) {
                    SfIcon(
                        systemName = if (visibleDaysCount == 7) "calendar" else "calendar.day.timeline.left",
                        contentDescription = "切换周末显示",
                    )
                }
                GlasmioIconButton(onClick = {
                    editingCustomRule = null
                    prefilledSlot = null
                    customSheetPage = CustomSheetPage.LIST
                    showCustomManager = true
                }) {
                    SfIcon("plus", contentDescription = "自定义课表")
                }
                GlasmioIconButton(onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (uiState.authenticated) onRefresh() else onLogin()
                }) {
                    SpinningRefreshIcon(isSyncing = uiState.isSyncing, contentDescription = "同步课表")
                }
            }
        }

        // Auto-scrolling lightweight Week selector strip with current-week dot
        LazyRow(
            state = weekStripState,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
        ) {
            items(weeks, key = { it }) { week ->
                val selected = week == displayedWeek
                val isCurrent = week == uiState.currentWeek
                val pillShape = ContinuousRoundedRectangle(999.dp)
                Row(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(
                            if (selected) colors.accent
                            else if (isDark) Color(0x991A202E) else Color(0xCCF0F4FA)
                        )
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectWeek(week)
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isCurrent) {
                        Box(
                            Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(if (selected) Color.White else colors.accent)
                        )
                    }
                    Text(
                        text = "第${week}周",
                        fontSize = 13.sp,
                        fontWeight = if (selected || isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White else colors.content,
                        maxLines = 1,
                    )
                }
            }
        }

        // Today focus strip
        if (todayCourses.isNotEmpty() || todayExams.isNotEmpty() || todayTasks.isNotEmpty()) {
            TodayFocusBanner(
                todayCourses = todayCourses,
                todayExams = todayExams,
                todayTasks = todayTasks,
                uiOpacity = uiOpacity,
                onCourseClick = { course ->
                    activeCourseStack = listOf(course)
                    activeCourseIdx = 0
                    courseDetailPage = CourseDetailPage.INFO
                },
                onExamClick = onOpenExamsTab,
                onTaskClick = onOpenTasksTab,
            )
        }

        // Empty / Login prompt state
        if (uiState.visibleCourses.isEmpty() && !uiState.isSyncing) {
            FrostedContentCard(
                cornerRadius = 24.dp,
                uiOpacityPercent = uiOpacity,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = if (uiState.authenticated) "本学期暂无课表数据" else "登录广工教务同步课表",
                        style = GlasmioTheme.typography.titleMedium,
                        color = colors.content,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "账号密码仅在学校官方统一认证页面提交，本地零密码留存。",
                        style = GlasmioTheme.typography.bodySmall,
                        color = colors.secondaryContent,
                        textAlign = TextAlign.Center,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FastActionButton(onClick = onLogin, prominent = true) {
                            Text(if (uiState.authenticated) "重新登录" else "前往登录")
                        }
                        if (uiState.authenticated) {
                            FastActionButton(onClick = onRefresh) {
                                Text("刷新数据")
                            }
                        }
                    }
                }
            }
        }

        // Interactive HorizontalPager Timetable Board
        FrostedContentCard(
            cornerRadius = 24.dp,
            uiOpacityPercent = uiOpacity,
            modifier = Modifier.fillMaxWidth(),
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val pageWeek = weeks[page]
                val pageCourses = coursesByWeek[pageWeek].orEmpty()
                val pageMonday = remember(uiState.store.anchor, pageWeek, uiState.store.semester) {
                    ScheduleDomain.dateForWeekday(uiState.store.anchor, pageWeek, 1)
                        ?: ScheduleDomain.fallbackSemesterStartMonday(uiState.store.semester)
                            .plusWeeks((pageWeek - 1).toLong())
                }
                val pageDates = remember(pageMonday) { (0L..6L).map { pageMonday.plusDays(it) } }
                val pageDateKeys = remember(pageDates) { pageDates.map { ScheduleDomain.localDateKey(it) } }

                val pageCoursesByDay = remember(pageCourses) {
                    val map = HashMap<Int, List<List<CourseOccurrence>>>()
                    for (day in 1..7) {
                        val dayList = pageCourses.filter { it.weekday == day }
                        if (dayList.isNotEmpty()) {
                            map[day] = dayList.groupBy { it.startPeriod }.values.toList()
                        }
                    }
                    map
                }

                val pageExamsByDay = remember(uiState.mergedExams, pageDateKeys) {
                    val map = HashMap<Int, MutableList<Pair<ExamRecord, Pair<Int, Int>>>>()
                    for (exam in uiState.mergedExams) {
                        val dayIdx = pageDateKeys.indexOf(exam.date)
                        if (dayIdx < 0) continue
                        val range = ExamDomain.examPeriodRange(exam) ?: continue
                        map.getOrPut(dayIdx + 1) { mutableListOf() }.add(exam to (range.startPeriod to range.endPeriod))
                    }
                    map
                }

                val pageHasWeekend = remember(pageCourses, pageExamsByDay) {
                    pageCourses.any { it.weekday >= 6 } || pageExamsByDay.containsKey(6) || pageExamsByDay.containsKey(7)
                }
                val pageDaysCount = when (uiState.store.weekendMode) {
                    WeekendMode.SHOW -> 7
                    WeekendMode.HIDE -> 5
                    WeekendMode.AUTO -> if (pageHasWeekend) 7 else 5
                }

                TimetableGridBoard(
                    visibleDaysCount = pageDaysCount,
                    weekDates = pageDates,
                    todayKey = todayKey,
                    nowMinuteOfDay = nowMinuteOfDay,
                    highlightedCourseKey = activeOrNextStatus?.course?.let { "${it.dateKey}|${it.startPeriod}|${it.name}" },
                    highlightedOngoing = activeOrNextStatus?.ongoing == true,
                    coursesByDay = pageCoursesByDay,
                    weekExamsByDay = pageExamsByDay,
                    isDark = isDark,
                    onCourseStackClick = { stack ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        activeCourseStack = stack
                        activeCourseIdx = 0
                        courseDetailPage = CourseDetailPage.INFO
                    },
                    onExamClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        activeExamSheet = it
                    },
                    onEmptySlotTap = { dateKey, period ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        editingCustomRule = null
                        val (sp, ep) = defaultBlockForPeriod(period)
                        prefilledSlot = PrefilledSlot(dateKey, sp, ep)
                        customSheetPage = CustomSheetPage.FORM
                        showCustomManager = true
                    },
                )
            }
        }

        // Subtle footer hint
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${visibleDaysCount}天同屏 · 点空格加课 · 左右滑切周",
                style = GlasmioTheme.typography.labelSmall.copy(shadow = headerShadow),
                color = subColor,
            )
            Text(
                text = "自定义课表 (${uiState.store.customCourseRules.size})",
                style = GlasmioTheme.typography.labelSmall,
                color = colors.accent,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable {
                    editingCustomRule = null
                    prefilledSlot = null
                    customSheetPage = CustomSheetPage.LIST
                    showCustomManager = true
                },
            )
        }
    }

    // Course detail + In-Sheet Reschedule (调课) BottomSheet
    val currentCourse = activeCourseStack.getOrNull(activeCourseIdx)
    GlasmioBottomSheet(
        visible = currentCourse != null,
        fitContent = courseDetailPage == CourseDetailPage.INFO,
        onDismissRequest = {
            activeCourseStack = emptyList()
            courseDetailPage = CourseDetailPage.INFO
        },
        topBar = {
            GlasmioSheetTopToolbar(
                title = if (courseDetailPage == CourseDetailPage.RESCHEDULE) {
                    "调课 · ${currentCourse?.name.orEmpty()}"
                } else {
                    currentCourse?.name.orEmpty()
                },
                navigation = if (courseDetailPage == CourseDetailPage.RESCHEDULE) {
                    {
                        GlasmioSheetToolbarButton(onClick = { courseDetailPage = CourseDetailPage.INFO }) {
                            SfIcon("chevron.left", "返回详情")
                        }
                    }
                } else null,
                actions = {
                    GlasmioSheetToolbarButton(onClick = {
                        activeCourseStack = emptyList()
                        courseDetailPage = CourseDetailPage.INFO
                    }) {
                        SfIcon("xmark", "关闭")
                    }
                },
            )
        },
    ) {
        if (currentCourse != null) {
            if (courseDetailPage == CourseDetailPage.INFO) {
                SheetBodyColumn(scrollable = true, verticalSpacing = 10.dp) {
                    if (activeCourseStack.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            activeCourseStack.forEachIndexed { idx, item ->
                                val selected = idx == activeCourseIdx
                                Box(
                                    modifier = Modifier
                                        .clip(ContinuousRoundedRectangle(999.dp))
                                        .background(if (selected) colors.accent else colors.secondaryContent.copy(alpha = 0.16f))
                                        .clickable { activeCourseIdx = idx }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${item.name}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (selected) Color.White else colors.content,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    val startClock = ScheduleDomain.clockForPeriod(currentCourse.startPeriod, true)
                    val endClock = ScheduleDomain.clockForPeriod(currentCourse.endPeriod, false)
                    val timeDesc = "${ScheduleDomain.formatCourseTime(currentCourse)} · $startClock-$endClock"

                    GroupedFormSection {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DetailInfoRow("时间", timeDesc)
                            if (currentCourse.dateKey.isNotEmpty()) DetailInfoRow("日期", currentCourse.dateKey)
                            if (currentCourse.room.isNotEmpty()) DetailInfoRow("教室", currentCourse.room)
                            if (currentCourse.teacher.isNotEmpty()) DetailInfoRow("教师", currentCourse.teacher)
                            if (currentCourse.classes.isNotEmpty()) DetailInfoRow("教学班", currentCourse.classes)
                            if (currentCourse.content.isNotEmpty()) DetailInfoRow("内容", currentCourse.content)
                        }
                    }

                    val copyPayload = listOf(
                        currentCourse.name,
                        timeDesc,
                        currentCourse.room,
                        currentCourse.teacher,
                    ).filter { it.isNotBlank() }.joinToString(" · ")

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FastActionButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                courseDetailPage = CourseDetailPage.RESCHEDULE
                            },
                            prominent = true,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("调课设置")
                        }
                        FastActionButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCopyText("课程信息", copyPayload)
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("复制信息")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (currentCourse.source == "school") {
                            FastActionButton(
                                onClick = {
                                    val target = currentCourse
                                    activeCourseStack = emptyList()
                                    confirmHideCourse = target
                                },
                                destructive = true,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("仅隐藏本节课程")
                            }
                        } else {
                            val ruleId = currentCourse.customRuleId.orEmpty()
                            if (currentCourse.recurring && currentCourse.dateKey.isNotEmpty()) {
                                FastActionButton(
                                    onClick = {
                                        onExcludeCustomDate(ruleId, currentCourse.dateKey)
                                        activeCourseStack = emptyList()
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("跳过本次")
                                }
                            }
                            FastActionButton(
                                onClick = {
                                    onDeleteCustomRule(ruleId)
                                    activeCourseStack = emptyList()
                                },
                                destructive = true,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("删除规则")
                            }
                        }
                    }
                }
            } else {
                RescheduleCourseFormBody(
                    uiState = uiState,
                    original = currentCourse,
                    defaultDate = todayKey,
                    onConfirm = { newDate, sp, ep, newRoom, newNote ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onRescheduleCourse(currentCourse, newDate, sp, ep, newRoom, newNote)
                        activeCourseStack = emptyList()
                        courseDetailPage = CourseDetailPage.INFO
                    },
                )
            }
        }
    }

    // Confirm hide school course dialog
    val pendingHide = confirmHideCourse
    GlasmioAlertDialog(
        visible = pendingHide != null,
        onDismissRequest = { confirmHideCourse = null },
        title = "隐藏这节学校课程？",
        message = "仅在本地隐藏《${pendingHide?.name.orEmpty()}》（${pendingHide?.dateKey.orEmpty()}），不改动教务系统，可随时在自定义课表里恢复。",
        buttons = listOf(
            GlasmioAlertButtonSpec("取消", { confirmHideCourse = null }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("确认隐藏", {
                pendingHide?.let(onHideSchoolCourse)
                confirmHideCourse = null
            }, GlasmioAlertButtonRole.Destructive),
        ),
    )

    // Exam quick preview sheet from timetable overlay
    val examDetail = activeExamSheet
    GlasmioBottomSheet(
        visible = examDetail != null,
        fitContent = true,
        onDismissRequest = { activeExamSheet = null },
        topBar = {
            GlasmioSheetTopToolbar(
                title = "考试 · ${examDetail?.course.orEmpty()}",
                actions = {
                    GlasmioSheetToolbarButton(onClick = { activeExamSheet = null }) {
                        SfIcon("xmark", "关闭")
                    }
                },
            )
        },
    ) {
        if (examDetail != null) {
            SheetBodyColumn(scrollable = true, verticalSpacing = 10.dp) {
                GroupedFormSection {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailInfoRow("日期", "${examDetail.dateLabel} ${examDetail.time}".trim())
                        if (examDetail.location.isNotEmpty()) DetailInfoRow("考场", examDetail.location)
                        if (examDetail.campus.isNotEmpty()) DetailInfoRow("校区", examDetail.campus)
                        if (examDetail.teachers.isNotEmpty()) DetailInfoRow("监考", examDetail.teachers)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    val examCopy = listOf(
                        examDetail.course,
                        "${examDetail.dateLabel} ${examDetail.time}".trim(),
                        examDetail.location,
                        examDetail.campus,
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    FastActionButton(
                        onClick = { onCopyText("考试信息", examCopy) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("复制考场")
                    }
                    FastActionButton(
                        onClick = {
                            activeExamSheet = null
                            onOpenExamsTab()
                        },
                        prominent = true,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("查看全部考试")
                    }
                }
            }
        }
    }

    // Semester Switcher Sheet
    val semesterCandidates = remember { buildRecentSemesterOptions() }
    GlasmioBottomSheet(
        visible = showSemesterSheet,
        fitContent = true,
        onDismissRequest = { showSemesterSheet = false },
        topBar = {
            GlasmioSheetTopToolbar(
                title = "切换学期",
                actions = {
                    GlasmioSheetToolbarButton(onClick = { showSemesterSheet = false }) {
                        SfIcon("xmark", "关闭")
                    }
                },
            )
        },
    ) {
        SheetBodyColumn(scrollable = true, verticalSpacing = 10.dp) {
            Text(
                text = "切换学期将自动同步对应学期的课表与考试安排（需保持教务登录有效）。",
                style = GlasmioTheme.typography.bodySmall,
                color = colors.secondaryContent,
            )
            GlasmioGroupedList {
                semesterCandidates.forEach { (code, label) ->
                    val active = code == uiState.store.semester
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSemesterSheet = false
                                onSwitchSemester(code)
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(label, style = GlasmioTheme.typography.bodyLarge, color = colors.content, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                            Text("学期码 $code", style = GlasmioTheme.typography.labelSmall, color = colors.secondaryContent)
                        }
                        if (active) {
                            SfIcon("checkmark", "当前学期", size = 16.dp, tint = colors.accent)
                        }
                    }
                }
            }
        }
    }

    // Unified Single-Sheet Custom Schedule Manager & Add/Edit Custom Course Form
    GlasmioBottomSheet(
        visible = showCustomManager,
        onDismissRequest = {
            showCustomManager = false
            customSheetPage = CustomSheetPage.LIST
            editingCustomRule = null
            prefilledSlot = null
        },
        topBar = {
            GlasmioSheetTopToolbar(
                title = when {
                    customSheetPage == CustomSheetPage.LIST -> "自定义课表"
                    editingCustomRule != null -> "编辑自定义课程"
                    else -> "添加自定义课程"
                },
                navigation = if (customSheetPage == CustomSheetPage.FORM) {
                    {
                        GlasmioSheetToolbarButton(onClick = {
                            customSheetPage = CustomSheetPage.LIST
                            editingCustomRule = null
                            prefilledSlot = null
                        }) {
                            SfIcon("chevron.left", "返回")
                        }
                    }
                } else null,
                actions = {
                    if (customSheetPage == CustomSheetPage.LIST) {
                        GlasmioSheetToolbarButton(onClick = {
                            editingCustomRule = null
                            prefilledSlot = null
                            customSheetPage = CustomSheetPage.FORM
                        }) {
                            SfIcon("plus", "添加课程")
                        }
                    }
                    GlasmioSheetToolbarButton(onClick = {
                        showCustomManager = false
                        customSheetPage = CustomSheetPage.LIST
                        editingCustomRule = null
                        prefilledSlot = null
                    }) {
                        SfIcon("xmark", "关闭")
                    }
                },
            )
        },
    ) {
        if (customSheetPage == CustomSheetPage.LIST) {
            SheetBodyColumn(scrollable = true, verticalSpacing = 12.dp) {
                FastActionButton(
                    onClick = {
                        editingCustomRule = null
                        prefilledSlot = null
                        customSheetPage = CustomSheetPage.FORM
                    },
                    prominent = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("添加自定义 / 调休课程")
                }

                Text(
                    text = "自定义规则 (${uiState.store.customCourseRules.size}) · 点击规则可编辑",
                    style = GlasmioTheme.typography.titleSmall,
                    color = colors.secondaryContent,
                )
                if (uiState.store.customCourseRules.isEmpty()) {
                    Text("暂无自定义课程规则（也可以直接点击课表空白格快速加课）", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                } else {
                    GlasmioGroupedList {
                        uiState.store.customCourseRules.forEach { rule ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editingCustomRule = rule
                                        prefilledSlot = null
                                        customSheetPage = CustomSheetPage.FORM
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(rule.name, style = GlasmioTheme.typography.bodyLarge, color = colors.content, fontWeight = FontWeight.Medium)
                                    Text(
                                        text = "${rule.startDate}${if (rule.repeat) " ~ ${rule.endDate} 每周" else " 单次"} · 第${rule.startPeriod}-${rule.endPeriod}节 ${rule.room}".trim(),
                                        style = GlasmioTheme.typography.bodySmall,
                                        color = colors.secondaryContent,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "编辑",
                                        color = colors.accent,
                                        style = GlasmioTheme.typography.labelLarge,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                                    )
                                    Text(
                                        text = "删除",
                                        color = colors.destructive,
                                        style = GlasmioTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clickable { onDeleteCustomRule(rule.id) }
                                            .padding(horizontal = 4.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (uiState.store.hiddenSchoolEntries.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "已隐藏 / 已调离学校课程 (${uiState.store.hiddenSchoolEntries.size})",
                            style = GlasmioTheme.typography.titleSmall,
                            color = colors.secondaryContent,
                        )
                        Text(
                            text = "全部恢复",
                            style = GlasmioTheme.typography.labelMedium,
                            color = colors.accent,
                            modifier = Modifier.clickable(onClick = onRestoreAllHidden),
                        )
                    }
                    GlasmioGroupedList {
                        uiState.store.hiddenSchoolEntries.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(entry.courseName, style = GlasmioTheme.typography.bodyMedium, color = colors.content)
                                    Text("${entry.dateKey} · ${entry.periodLabel}", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                                }
                                Text(
                                    text = "恢复",
                                    color = colors.accent,
                                    style = GlasmioTheme.typography.labelLarge,
                                    modifier = Modifier
                                        .clickable { onRestoreHidden(entry.key) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            CustomCourseFormBody(
                uiState = uiState,
                initial = editingCustomRule,
                prefilled = prefilledSlot,
                defaultDate = todayKey,
                onSave = { rule ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSaveCustomRule(rule)
                    editingCustomRule = null
                    prefilledSlot = null
                    customSheetPage = CustomSheetPage.LIST
                    showCustomManager = false
                },
            )
        }
    }
}

private fun parseClockMinutes(hhmm: String): Int {
    val parts = hhmm.split(":")
    return (parts.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
}

private fun resolveTodayCourseStatus(todayCourses: List<CourseOccurrence>, nowMin: Int): TodayCourseStatus? {
    for (c in todayCourses) {
        val startMin = parseClockMinutes(ScheduleDomain.clockForPeriod(c.startPeriod, true))
        val endMin = parseClockMinutes(ScheduleDomain.clockForPeriod(c.endPeriod, false))
        if (nowMin in startMin..endMin) {
            return TodayCourseStatus(c, true, "上课中 · ${c.name.take(6)}")
        }
        if (nowMin < startMin) {
            val diff = startMin - nowMin
            val lead = if (diff < 60) "${diff}分后" else "${diff / 60}小时后"
            return TodayCourseStatus(c, false, "$lead · ${c.name.take(5)}")
        }
    }
    return null
}

private fun buildRecentSemesterOptions(): List<Pair<String, String>> {
    val cur = ScheduleDomain.detectDefaultSemester()
    val baseYear = cur.take(4).toIntOrNull() ?: LocalDate.now().year
    val list = mutableListOf<Pair<String, String>>()
    for (y in (baseYear + 1) downTo (baseYear - 3)) {
        val fall = "${y}01"
        val spring = "${y}02"
        list.add(spring to ScheduleDomain.semesterDisplayLabel(spring))
        list.add(fall to ScheduleDomain.semesterDisplayLabel(fall))
    }
    return list
}

private fun currentTimeRowPosition(minuteOfDay: Int): Float? {
    val periods = ScheduleDomain.PERIOD_TIMES
    val firstStart = parseClockMinutes(periods.first().start)
    val lastEnd = parseClockMinutes(periods.last().end)
    if (minuteOfDay < firstStart - 20 || minuteOfDay > lastEnd + 20) return null
    if (minuteOfDay <= firstStart) return 0f
    if (minuteOfDay >= lastEnd) return 12f

    for (i in periods.indices) {
        val s = parseClockMinutes(periods[i].start)
        val e = parseClockMinutes(periods[i].end)
        if (minuteOfDay in s..e) {
            return i + (minuteOfDay - s).toFloat() / (e - s).coerceAtLeast(1)
        }
        if (i + 1 < periods.size) {
            val nextS = parseClockMinutes(periods[i + 1].start)
            if (minuteOfDay in e..nextS) {
                return (i + 1).toFloat()
            }
        }
    }
    return null
}

@Composable
private fun TodayFocusBanner(
    todayCourses: List<CourseOccurrence>,
    todayExams: List<ExamRecord>,
    todayTasks: List<edu.gdut.schedule.domain.TaskRecord>,
    uiOpacity: Int,
    onCourseClick: (CourseOccurrence) -> Unit,
    onExamClick: () -> Unit,
    onTaskClick: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        todayExams.forEach { exam ->
            FrostedContentCard(cornerRadius = 16.dp, uiOpacityPercent = uiOpacity, onClick = onExamClick) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusPill("今日考试", colors.accent.copy(alpha = 0.18f), colors.accent)
                    Text("${exam.course} ${exam.time}", style = GlasmioTheme.typography.bodySmall, color = colors.content, maxLines = 1)
                }
            }
        }
        todayTasks.forEach { task ->
            val cd = TaskDomain.taskCountdown(task)
            FrostedContentCard(cornerRadius = 16.dp, uiOpacityPercent = uiOpacity, onClick = onTaskClick) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusPill(cd.label, colors.destructive.copy(alpha = 0.18f), colors.destructive)
                    Text(task.title, style = GlasmioTheme.typography.bodySmall, color = colors.content, maxLines = 1)
                }
            }
        }
        todayCourses.forEach { course ->
            FrostedContentCard(cornerRadius = 16.dp, uiOpacityPercent = uiOpacity, onClick = { onCourseClick(course) }) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        ScheduleDomain.clockForPeriod(course.startPeriod, true),
                        style = GlasmioTheme.typography.labelMedium,
                        color = colors.accent,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${course.name}${if (course.room.isNotEmpty()) " · ${course.room}" else ""}",
                        style = GlasmioTheme.typography.bodySmall,
                        color = colors.content,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimetableGridBoard(
    visibleDaysCount: Int,
    weekDates: List<LocalDate>,
    todayKey: String,
    nowMinuteOfDay: Int,
    highlightedCourseKey: String?,
    highlightedOngoing: Boolean,
    coursesByDay: Map<Int, List<List<CourseOccurrence>>>,
    weekExamsByDay: Map<Int, List<Pair<ExamRecord, Pair<Int, Int>>>>,
    isDark: Boolean,
    onCourseStackClick: (List<CourseOccurrence>) -> Unit,
    onExamClick: (ExamRecord) -> Unit,
    onEmptySlotTap: (String, Int) -> Unit,
) {
    val colors = GlasmioTheme.colors
    val rowHeight: Dp = 54.dp
    val timeColWidth: Dp = 38.dp
    val sepSubtle = colors.separator.copy(alpha = 0.16f)
    val timeLineColor = Color(0xFFFF3B30)
    val todayDayIdx = remember(weekDates, todayKey, visibleDaysCount) {
        (1..visibleDaysCount).firstOrNull { ScheduleDomain.localDateKey(weekDates[it - 1]) == todayKey }
    }
    val timeRowPos = remember(todayDayIdx, nowMinuteOfDay) {
        if (todayDayIdx != null) currentTimeRowPosition(nowMinuteOfDay) else null
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp)) {
        // Day headers
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(timeColWidth))
            for (day in 1..visibleDaysCount) {
                val date = weekDates[day - 1]
                val isToday = day == todayDayIdx
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 2.dp)
                        .clip(ContinuousRoundedRectangle(10.dp))
                        .background(if (isToday) colors.accent.copy(alpha = 0.18f) else Color.Transparent)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = ScheduleDomain.DAY_NAMES[day],
                        fontSize = 11.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        color = if (isToday) colors.accent else colors.content,
                    )
                    Text(
                        text = "${date.monthValue}/${date.dayOfMonth}",
                        fontSize = 10.sp,
                        color = if (isToday) colors.accent else colors.secondaryContent,
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Grid body
        val totalHeight = rowHeight * 12
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(totalHeight)
                .drawBehind {
                    val leftX = timeColWidth.toPx()
                    val stepY = rowHeight.toPx()
                    val strokePx = 0.5.dp.toPx()
                    for (p in 1..12) {
                        val y = p * stepY
                        drawLine(
                            color = sepSubtle,
                            start = Offset(leftX, y),
                            end = Offset(size.width, y),
                            strokeWidth = strokePx,
                        )
                    }
                }
                .drawWithContent {
                    drawContent()
                    if (todayDayIdx != null && timeRowPos != null) {
                        val leftX = timeColWidth.toPx()
                        val colWidth = (size.width - leftX) / visibleDaysCount.toFloat()
                        val startX = leftX + (todayDayIdx - 1) * colWidth
                        val endX = startX + colWidth
                        val y = timeRowPos * rowHeight.toPx()
                        drawLine(
                            color = timeLineColor,
                            start = Offset(startX, y),
                            end = Offset(endX, y),
                            strokeWidth = 1.6.dp.toPx(),
                        )
                        drawCircle(
                            color = timeLineColor,
                            radius = 3.2.dp.toPx(),
                            center = Offset(startX + 2.dp.toPx(), y),
                        )
                    }
                },
        ) {
            // Left period column showing period index + exact 45-min start & end times
            Column(modifier = Modifier.width(timeColWidth).fillMaxHeight()) {
                for (pt in ScheduleDomain.PERIOD_TIMES) {
                    Column(
                        modifier = Modifier.height(rowHeight).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = pt.period.toString(),
                            fontSize = 11.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.content,
                        )
                        Text(
                            text = pt.start,
                            fontSize = 8.5.sp,
                            lineHeight = 9.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.secondaryContent,
                            maxLines = 1,
                        )
                        Text(
                            text = pt.end,
                            fontSize = 7.8.sp,
                            lineHeight = 9.sp,
                            color = colors.secondaryContent.copy(alpha = 0.72f),
                            maxLines = 1,
                        )
                    }
                }
            }

            // Day columns: tapping empty space computes exact period (1..12) with 0 extra layout nodes!
            val cardShape = remember { ContinuousRoundedRectangle(10.dp) }
            val titleFontSp = if (visibleDaysCount <= 5) 11.sp else 10.sp
            val titleLineSp = if (visibleDaysCount <= 5) 13.sp else 12.sp

            for (day in 1..visibleDaysCount) {
                val stacks = coursesByDay[day].orEmpty()
                val dayExams = weekExamsByDay[day].orEmpty()
                val dayDateKey = ScheduleDomain.localDateKey(weekDates[day - 1])

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 1.5.dp)
                        .pointerInput(dayDateKey) {
                            detectTapGestures { tapOffset ->
                                val periodHeightPx = size.height / 12f
                                if (periodHeightPx > 0f) {
                                    val tappedPeriod = ((tapOffset.y / periodHeightPx).toInt() + 1).coerceIn(1, 12)
                                    onEmptySlotTap(dayDateKey, tappedPeriod)
                                }
                            }
                        },
                ) {
                    stacks.forEach { stack ->
                        val primary = stack.first()
                        val span = (primary.endPeriod - primary.startPeriod + 1).coerceAtLeast(1)
                        val topOffset = rowHeight * (primary.startPeriod - 1)
                        val blockHeight = rowHeight * span - 3.dp
                        val pal = COURSE_PALETTE[(primary.name.hashCode() and 0x7fffffff) % COURSE_PALETTE.size]
                        val accentBar = if (isDark) pal.accentDark else pal.accentLight
                        val isHighlighted = highlightedCourseKey != null &&
                            "${primary.dateKey}|${primary.startPeriod}|${primary.name}" == highlightedCourseKey
                        val borderColor = when {
                            isHighlighted && highlightedOngoing -> Color(0xFF38BDF8)
                            isHighlighted -> colors.accent
                            isDark -> Color.White.copy(alpha = 0.14f)
                            else -> accentBar.copy(alpha = 0.25f)
                        }

                        Box(
                            modifier = Modifier
                                .padding(top = topOffset + 1.5.dp)
                                .fillMaxWidth()
                                .height(blockHeight)
                                .clip(cardShape)
                                .background(if (isDark) pal.bgDark else pal.bgLight)
                                .border(BorderStroke(if (isHighlighted) 1.4.dp else 0.6.dp, borderColor), cardShape)
                                .drawBehind {
                                    // Crisp 2.5dp left accent bar
                                    val barW = 2.6.dp.toPx()
                                    val padV = 5.dp.toPx()
                                    drawRoundRect(
                                        color = accentBar,
                                        topLeft = Offset(0f, padV),
                                        size = Size(barW, (size.height - padV * 2f).coerceAtLeast(4f)),
                                        cornerRadius = CornerRadius(barW, barW),
                                    )
                                }
                                .clickable { onCourseStackClick(stack) }
                                .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (isHighlighted) {
                                        Text(
                                            text = if (highlightedOngoing) "● 进行中" else "下节",
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (highlightedOngoing) Color(0xFF38BDF8) else colors.accent,
                                            maxLines = 1,
                                        )
                                    }
                                    Text(
                                        text = primary.name,
                                        color = if (isDark) pal.textDark else pal.textLight,
                                        fontSize = titleFontSp,
                                        lineHeight = titleLineSp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = if (span >= 3) 4 else 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (primary.room.isNotEmpty()) {
                                    Text(
                                        text = primary.room,
                                        color = (if (isDark) pal.textDark else pal.textLight).copy(alpha = 0.86f),
                                        fontSize = 9.sp,
                                        lineHeight = 10.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (stack.size > 1) {
                                Text(
                                    text = "+${stack.size - 1}",
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .clip(ContinuousRoundedRectangle(6.dp))
                                        .background(colors.accent)
                                        .padding(horizontal = 3.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }

                    // Exam overlays (distinct blue pill)
                    dayExams.forEach { (exam, range) ->
                        val span = (range.second - range.first + 1).coerceAtLeast(1)
                        val topOffset = rowHeight * (range.first - 1)
                        val blockHeight = rowHeight * span - 3.dp
                        Box(
                            modifier = Modifier
                                .padding(top = topOffset + 1.5.dp)
                                .fillMaxWidth()
                                .height(blockHeight)
                                .clip(cardShape)
                                .background(if (isDark) EXAM_OVERLAY_DARK else EXAM_OVERLAY_LIGHT)
                                .clickable { onExamClick(exam) }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                        ) {
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "考·${exam.course}",
                                    color = Color.White,
                                    fontSize = titleFontSp,
                                    lineHeight = titleLineSp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (exam.location.isNotEmpty()) {
                                    Text(
                                        text = exam.location,
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontSize = 9.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RescheduleCourseFormBody(
    uiState: AppUiState,
    original: CourseOccurrence,
    defaultDate: String,
    onConfirm: (String, Int, Int, String, String) -> Unit,
) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    var targetDate by remember(original) { mutableStateOf(original.dateKey.ifBlank { defaultDate }) }
    var startPeriod by remember(original) { mutableStateOf(original.startPeriod.toString()) }
    var endPeriod by remember(original) { mutableStateOf(original.endPeriod.toString()) }
    var room by remember(original) { mutableStateOf(original.room) }
    var note by remember(original) { mutableStateOf("") }
    var errorHint by remember(original) { mutableStateOf("") }

    val sp = startPeriod.toIntOrNull()?.coerceIn(1, 12) ?: original.startPeriod
    val ep = (endPeriod.toIntOrNull()?.coerceIn(1, 12) ?: sp).coerceAtLeast(sp)

    val conflicts = remember(
        targetDate,
        sp,
        ep,
        original,
        uiState.store.schoolCourses,
        uiState.store.customCourseRules,
        uiState.store.hiddenSchoolEntries,
        uiState.store.anchor,
    ) {
        if (ScheduleDomain.parseDateKey(targetDate.trim()) == null) emptyList()
        else {
            val hiddenWithSelf = uiState.store.hiddenSchoolEntries.map { it.key }.toMutableSet()
            if (original.source == "school") {
                hiddenWithSelf.add(original.schoolOccurrenceKey.ifEmpty { ScheduleDomain.schoolOccurrenceKey(original) })
            }
            val probe = CustomCourseRule(
                id = "reschedule-probe",
                name = original.name,
                startDate = targetDate.trim(),
                endDate = targetDate.trim(),
                repeat = false,
                startPeriod = sp,
                endPeriod = ep,
            )
            ScheduleDomain.findCustomCourseConflicts(
                rule = probe,
                schoolCourses = uiState.store.schoolCourses,
                customRules = uiState.store.customCourseRules.filterNot { it.id == original.customRuleId },
                anchor = uiState.store.anchor,
                hiddenSchoolKeys = hiddenWithSelf,
            )
        }
    }

    SheetBodyColumn(scrollable = true, verticalSpacing = 12.dp) {
        Text(
            text = "原时段：${original.dateKey.ifEmpty { "第${original.week}周" }} ${ScheduleDomain.formatCourseTime(original)}${if (original.room.isNotEmpty()) " · ${original.room}" else ""}",
            style = GlasmioTheme.typography.bodySmall,
            color = colors.secondaryContent,
        )

        GroupedFormSection {
            LabeledTextFieldRow(
                label = "调整后日期 *",
                value = targetDate,
                onValueChange = { targetDate = it; errorHint = "" },
                placeholder = "YYYY-MM-DD",
                trailingActionText = "选日期",
                onTrailingAction = { showNativeDatePicker(context, targetDate) { targetDate = it; errorHint = "" } },
            )
            LabeledFormDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QUICK_PERIOD_PRESETS.forEach { (label, pair) ->
                    val active = sp == pair.first && ep == pair.second
                    Box(
                        modifier = Modifier
                            .clip(ContinuousRoundedRectangle(999.dp))
                            .background(if (active) colors.accent else colors.secondaryContent.copy(alpha = 0.16f))
                            .clickable {
                                startPeriod = pair.first.toString()
                                endPeriod = pair.second.toString()
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = if (active) Color.White else colors.content, maxLines = 1)
                    }
                }
            }
            LabeledFormDivider()
            Row(modifier = Modifier.fillMaxWidth()) {
                LabeledTextFieldRow(
                    label = "起始节 (1-12)",
                    value = startPeriod,
                    onValueChange = { startPeriod = it },
                    placeholder = "1",
                    modifier = Modifier.weight(1f),
                )
                LabeledTextFieldRow(
                    label = "结束节 (1-12)",
                    value = endPeriod,
                    onValueChange = { endPeriod = it },
                    placeholder = "2",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        GroupedFormSection {
            LabeledTextFieldRow(
                label = "新教室（可修改）",
                value = room,
                onValueChange = { room = it },
                placeholder = "保持原教室或填写新教室",
            )
            LabeledFormDivider()
            LabeledTextFieldRow(
                label = "调课备注（可选）",
                value = note,
                onValueChange = { note = it },
                placeholder = "如：国庆调休 / 老师临时调课",
            )
        }

        if (conflicts.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousRoundedRectangle(14.dp))
                    .background(colors.destructive.copy(alpha = 0.14f))
                    .padding(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("新时段检测到 ${conflicts.size} 处冲突", color = colors.destructive, style = GlasmioTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    conflicts.take(3).forEach {
                        Text(ScheduleDomain.describeCourseConflict(it), color = colors.secondaryContent, style = GlasmioTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (errorHint.isNotEmpty()) {
            Text(errorHint, color = colors.destructive, style = GlasmioTheme.typography.bodySmall)
        }

        FastActionButton(
            onClick = {
                val td = targetDate.trim()
                if (ScheduleDomain.parseDateKey(td) == null) {
                    errorHint = "日期格式应为 YYYY-MM-DD（如 $defaultDate）"
                } else {
                    onConfirm(td, sp, ep, room.trim(), note.trim())
                }
            },
            prominent = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("确认调课（原课次自动移至新时段）")
        }
    }
}

@Composable
private fun CustomCourseFormBody(
    uiState: AppUiState,
    initial: CustomCourseRule?,
    prefilled: PrefilledSlot?,
    defaultDate: String,
    onSave: (CustomCourseRule) -> Unit,
) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    var name by remember(initial, prefilled) { mutableStateOf(initial?.name.orEmpty()) }
    var room by remember(initial, prefilled) { mutableStateOf(initial?.room.orEmpty()) }
    var teacher by remember(initial, prefilled) { mutableStateOf(initial?.teacher.orEmpty()) }
    var startDate by remember(initial, prefilled) {
        mutableStateOf(initial?.startDate?.ifBlank { defaultDate } ?: prefilled?.dateKey ?: defaultDate)
    }
    var endDate by remember(initial, prefilled) {
        mutableStateOf(initial?.endDate?.ifBlank { defaultDate } ?: prefilled?.dateKey ?: defaultDate)
    }
    var repeat by remember(initial, prefilled) { mutableStateOf(initial?.repeat ?: false) }
    var startPeriod by remember(initial, prefilled) {
        mutableStateOf((initial?.startPeriod ?: prefilled?.startPeriod ?: 1).toString())
    }
    var endPeriod by remember(initial, prefilled) {
        mutableStateOf((initial?.endPeriod ?: prefilled?.endPeriod ?: 2).toString())
    }
    var note by remember(initial, prefilled) { mutableStateOf(initial?.note.orEmpty()) }
    var errorHint by remember(initial, prefilled) { mutableStateOf("") }

    val sp = startPeriod.toIntOrNull()?.coerceIn(1, 12) ?: 1
    val ep = (endPeriod.toIntOrNull()?.coerceIn(1, 12) ?: sp).coerceAtLeast(sp)

    val conflicts = remember(
        startDate,
        endDate,
        repeat,
        sp,
        ep,
        initial?.id,
        uiState.store.schoolCourses,
        uiState.store.customCourseRules,
        uiState.store.hiddenSchoolEntries,
        uiState.store.anchor,
    ) {
        if (ScheduleDomain.parseDateKey(startDate.trim()) == null) emptyList()
        else {
            val probe = CustomCourseRule(
                id = initial?.id ?: "draft",
                name = "draft",
                startDate = startDate.trim(),
                endDate = if (repeat) endDate.trim() else startDate.trim(),
                repeat = repeat,
                startPeriod = sp,
                endPeriod = ep,
            )
            ScheduleDomain.findCustomCourseConflicts(
                rule = probe,
                schoolCourses = uiState.store.schoolCourses,
                customRules = uiState.store.customCourseRules.filterNot { it.id == initial?.id },
                anchor = uiState.store.anchor,
                hiddenSchoolKeys = uiState.store.hiddenSchoolEntries.map { it.key }.toSet(),
            )
        }
    }

    SheetBodyColumn(scrollable = true, verticalSpacing = 12.dp) {
        GroupedFormSection {
            LabeledTextFieldRow(
                label = "课程名称 *",
                value = name,
                onValueChange = { name = it; errorHint = "" },
                placeholder = "如：工程热力学实验",
            )
            LabeledFormDivider()
            LabeledTextFieldRow(
                label = "教室地点（可选）",
                value = room,
                onValueChange = { room = it },
                placeholder = "如：教4-207",
            )
            LabeledFormDivider()
            LabeledTextFieldRow(
                label = "授课教师（可选）",
                value = teacher,
                onValueChange = { teacher = it },
                placeholder = "输入教师姓名",
            )
        }

        GroupedFormSection {
            LabeledTextFieldRow(
                label = "开始日期 *",
                value = startDate,
                onValueChange = { startDate = it; errorHint = "" },
                placeholder = "YYYY-MM-DD",
                trailingActionText = "选日期",
                onTrailingAction = { showNativeDatePicker(context, startDate) { startDate = it; errorHint = "" } },
            )
            LabeledFormDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("每周重复", style = GlasmioTheme.typography.bodyLarge, color = colors.content)
                GlasmioSwitch(checked = repeat, onCheckedChange = { repeat = it })
            }
            if (repeat) {
                LabeledFormDivider()
                LabeledTextFieldRow(
                    label = "结束日期 *",
                    value = endDate,
                    onValueChange = { endDate = it; errorHint = "" },
                    placeholder = "YYYY-MM-DD",
                    trailingActionText = "选日期",
                    onTrailingAction = { showNativeDatePicker(context, endDate) { endDate = it; errorHint = "" } },
                )
            }
            LabeledFormDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QUICK_PERIOD_PRESETS.forEach { (label, pair) ->
                    val active = sp == pair.first && ep == pair.second
                    Box(
                        modifier = Modifier
                            .clip(ContinuousRoundedRectangle(999.dp))
                            .background(if (active) colors.accent else colors.secondaryContent.copy(alpha = 0.16f))
                            .clickable {
                                startPeriod = pair.first.toString()
                                endPeriod = pair.second.toString()
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = if (active) Color.White else colors.content, maxLines = 1)
                    }
                }
            }
            LabeledFormDivider()
            Row(modifier = Modifier.fillMaxWidth()) {
                LabeledTextFieldRow(
                    label = "起始节 (1-12)",
                    value = startPeriod,
                    onValueChange = { startPeriod = it },
                    placeholder = "1",
                    modifier = Modifier.weight(1f),
                )
                LabeledTextFieldRow(
                    label = "结束节 (1-12)",
                    value = endPeriod,
                    onValueChange = { endPeriod = it },
                    placeholder = "2",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        GroupedFormSection {
            LabeledTextFieldRow(
                label = "备注（可选）",
                value = note,
                onValueChange = { note = it },
                placeholder = "调休说明或携带物品",
            )
        }

        if (conflicts.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousRoundedRectangle(14.dp))
                    .background(colors.destructive.copy(alpha = 0.14f))
                    .padding(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("检测到 ${conflicts.size} 处时间冲突", color = colors.destructive, style = GlasmioTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    conflicts.take(3).forEach {
                        Text(ScheduleDomain.describeCourseConflict(it), color = colors.secondaryContent, style = GlasmioTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (errorHint.isNotEmpty()) {
            Text(errorHint, color = colors.destructive, style = GlasmioTheme.typography.bodySmall)
        }

        FastActionButton(
            onClick = {
                val trimmedName = name.trim()
                val sd = startDate.trim()
                val ed = if (repeat) endDate.trim() else sd
                when {
                    trimmedName.isEmpty() -> errorHint = "请先填写课程名称"
                    ScheduleDomain.parseDateKey(sd) == null -> errorHint = "开始日期格式应为 YYYY-MM-DD（如 $defaultDate）"
                    repeat && ScheduleDomain.parseDateKey(ed) == null -> errorHint = "结束日期格式应为 YYYY-MM-DD"
                    else -> {
                        onSave(
                            CustomCourseRule(
                                id = initial?.id.orEmpty(),
                                name = trimmedName,
                                teacher = teacher.trim(),
                                room = room.trim(),
                                startDate = sd,
                                endDate = ed,
                                repeat = repeat,
                                startPeriod = sp,
                                endPeriod = ep,
                                note = note.trim(),
                                excludedDates = initial?.excludedDates.orEmpty(),
                            )
                        )
                    }
                }
            },
            prominent = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (initial == null) "保存课程" else "更新课程")
        }
    }
}

@Composable
fun DetailInfoRow(label: String, value: String) {
    val colors = GlasmioTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, style = GlasmioTheme.typography.bodyMedium, color = colors.secondaryContent, modifier = Modifier.width(64.dp))
        Text(value, style = GlasmioTheme.typography.bodyMedium, color = colors.content, modifier = Modifier.weight(1f))
    }
}
