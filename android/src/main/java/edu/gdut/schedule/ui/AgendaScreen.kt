package edu.gdut.schedule.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import edu.gdut.schedule.domain.ExamDomain
import edu.gdut.schedule.domain.ExamRecord
import edu.gdut.schedule.domain.ScheduleDomain
import edu.gdut.schedule.domain.TaskDomain
import edu.gdut.schedule.domain.TaskRecord
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioBottomSheet
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioSheetToolbarButton
import io.github.neoruaa.glasmio.ui.GlasmioSheetTopToolbar
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import java.time.LocalDate

@Composable
fun AgendaScreen(
    uiState: AppUiState,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onSelectSubTab: (AgendaSubTab) -> Unit,
    onRefresh: () -> Unit,
    onSaveCustomExam: (ExamRecord) -> Unit,
    onDeleteCustomExam: (String) -> Unit,
    onSaveTask: (String?, String, String, String, String, String, List<String>) -> Unit,
    onToggleTaskDone: (String) -> Unit,
    onDeleteTask: (String) -> Unit,
    onTogglePinTask: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
) {
    val colors = GlasmioTheme.colors
    val haptics = LocalHapticFeedback.current
    val uiOpacity = uiState.store.backgroundSettings.uiOpacity
    var expandedExamIds by remember { mutableStateOf(setOf<String>()) }
    var showEndedExams by remember { mutableStateOf(false) }
    var showDoneTasks by remember { mutableStateOf(false) }
    var editingExam by remember { mutableStateOf<ExamRecord?>(null) }
    var showExamForm by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskRecord?>(null) }
    var showTaskForm by remember { mutableStateOf(false) }
    var confirmDeleteTask by remember { mutableStateOf<TaskRecord?>(null) }
    var confirmDeleteExam by remember { mutableStateOf<ExamRecord?>(null) }

    val nowMs = remember(uiState.mergedExams, uiState.sortedTasks) { System.currentTimeMillis() }
    val upcomingExams = remember(uiState.mergedExams, nowMs) {
        uiState.mergedExams.filter { !ExamDomain.examCountdown(it, nowMs).ended }
    }
    val endedExams = remember(uiState.mergedExams, nowMs) {
        uiState.mergedExams.filter { ExamDomain.examCountdown(it, nowMs).ended }
    }
    val pendingTasks = remember(uiState.sortedTasks) { uiState.sortedTasks.filter { !it.done } }
    val doneTasks = remember(uiState.sortedTasks) { uiState.sortedTasks.filter { it.done } }
    val segmentItems = remember(upcomingExams.size, pendingTasks.size) {
        listOf(
            AgendaSubTab.EXAMS to "考试 (${upcomingExams.size})",
            AgendaSubTab.TASKS to "事项 DDL (${pendingTasks.size})",
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header", contentType = "header") {
            HeroPageHeader(
                title = "日程",
                subtitle = "${upcomingExams.size} 场待考 · ${pendingTasks.size} 项待办",
                hasCustomWallpaper = uiState.hasCustomBackground,
            ) {
                GlasmioIconButton(onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (uiState.agendaSubTab == AgendaSubTab.EXAMS) {
                        editingExam = null
                        showExamForm = true
                    } else {
                        editingTask = null
                        showTaskForm = true
                    }
                }) {
                    SfIcon("plus", "添加")
                }
                if (uiState.agendaSubTab == AgendaSubTab.EXAMS) {
                    GlasmioIconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRefresh()
                    }) {
                        SpinningRefreshIcon(isSyncing = uiState.isSyncing, contentDescription = "刷新考试")
                    }
                }
            }
        }

        item(key = "segment", contentType = "segment") {
            GlasmioSegmentedControl(
                items = segmentItems,
                selected = uiState.agendaSubTab,
                onSelected = onSelectSubTab,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (uiState.agendaSubTab == AgendaSubTab.EXAMS) {
            if (upcomingExams.isEmpty()) {
                item(key = "empty-exams", contentType = "empty") {
                    FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("暂无待参加的考试安排", style = GlasmioTheme.typography.titleMedium, color = colors.content)
                            Text("官方考试同步后会自动按时间倒计时排序并映射到周课表。", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                            FastActionButton(
                                onClick = { editingExam = null; showExamForm = true },
                                prominent = true,
                            ) {
                                Text("添加本地自定义考试")
                            }
                        }
                    }
                }
            } else {
                items(upcomingExams, key = { "ex-${it.id}" }, contentType = { "exam" }) { exam ->
                    ExamCardItem(
                        exam = exam,
                        nowMs = nowMs,
                        uiOpacity = uiOpacity,
                        expanded = exam.id in expandedExamIds,
                        onToggleExpand = {
                            expandedExamIds = if (exam.id in expandedExamIds) expandedExamIds - exam.id else expandedExamIds + exam.id
                        },
                        onEdit = if (exam.source == "custom") { { editingExam = exam; showExamForm = true } } else null,
                        onDelete = if (exam.source == "custom") { { confirmDeleteExam = exam } } else null,
                        onCopy = {
                            val payload = listOf(
                                exam.course,
                                "${exam.dateLabel} ${exam.time}".trim(),
                                exam.location,
                                exam.campus,
                            ).filter { it.isNotBlank() }.joinToString(" · ")
                            onCopyText("考试信息", payload)
                        },
                    )
                }
            }

            if (endedExams.isNotEmpty()) {
                item(key = "ended-exams-toggle", contentType = "toggle") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showEndedExams = !showEndedExams }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("已结束考试 (${endedExams.size})", style = GlasmioTheme.typography.titleSmall, color = colors.secondaryContent)
                        SfIcon(if (showEndedExams) "chevron.up" else "chevron.down", null, size = 16.dp, tint = colors.secondaryContent)
                    }
                }
                if (showEndedExams) {
                    items(endedExams, key = { "ex-end-${it.id}" }, contentType = { "exam" }) { exam ->
                        ExamCardItem(
                            exam = exam,
                            nowMs = nowMs,
                            uiOpacity = uiOpacity,
                            expanded = exam.id in expandedExamIds,
                            onToggleExpand = {
                                expandedExamIds = if (exam.id in expandedExamIds) expandedExamIds - exam.id else expandedExamIds + exam.id
                            },
                            onEdit = if (exam.source == "custom") { { editingExam = exam; showExamForm = true } } else null,
                            onDelete = if (exam.source == "custom") { { confirmDeleteExam = exam } } else null,
                            onCopy = {
                                val payload = listOf(
                                    exam.course,
                                    "${exam.dateLabel} ${exam.time}".trim(),
                                    exam.location,
                                    exam.campus,
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                                onCopyText("考试信息", payload)
                            },
                        )
                    }
                }
            }
        } else {
            if (pendingTasks.isEmpty()) {
                item(key = "empty-tasks", contentType = "empty") {
                    FrostedContentCard(cornerRadius = 22.dp, uiOpacityPercent = uiOpacity, modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("暂无待办事项 DDL", style = GlasmioTheme.typography.titleMedium, color = colors.content)
                            Text("支持 7天 / 3天 / 1天 / 当天 09:00 静默提醒 + 临近 2 小时响铃冲刺，以及一键上岛盯办。", style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
                            FastActionButton(
                                onClick = { editingTask = null; showTaskForm = true },
                                prominent = true,
                            ) {
                                Text("新建事项 DDL")
                            }
                        }
                    }
                }
            } else {
                items(pendingTasks, key = { "tk-${it.id}" }, contentType = { "task" }) { task ->
                    TaskCardItem(
                        task = task,
                        nowMs = nowMs,
                        uiOpacity = uiOpacity,
                        onToggleDone = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleTaskDone(task.id)
                        },
                        onTogglePin = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTogglePinTask(task.id)
                        },
                        onEdit = { editingTask = task; showTaskForm = true },
                        onDelete = { confirmDeleteTask = task },
                    )
                }
            }

            if (doneTasks.isNotEmpty()) {
                item(key = "done-tasks-toggle", contentType = "toggle") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDoneTasks = !showDoneTasks }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("已完成事项 (${doneTasks.size})", style = GlasmioTheme.typography.titleSmall, color = colors.secondaryContent)
                        SfIcon(if (showDoneTasks) "chevron.up" else "chevron.down", null, size = 16.dp, tint = colors.secondaryContent)
                    }
                }
                if (showDoneTasks) {
                    items(doneTasks, key = { "tk-done-${it.id}" }, contentType = { "task" }) { task ->
                        TaskCardItem(
                            task = task,
                            nowMs = nowMs,
                            uiOpacity = uiOpacity,
                            onToggleDone = { onToggleTaskDone(task.id) },
                            onTogglePin = { },
                            onEdit = { editingTask = task; showTaskForm = true },
                            onDelete = { confirmDeleteTask = task },
                        )
                    }
                }
            }
        }
    }

    // Confirm delete task
    val delTask = confirmDeleteTask
    GlasmioAlertDialog(
        visible = delTask != null,
        onDismissRequest = { confirmDeleteTask = null },
        title = "删除这条事项？",
        message = "将永久删除「${delTask?.title.orEmpty()}」及其关联的提醒与日历日程。",
        buttons = listOf(
            GlasmioAlertButtonSpec("取消", { confirmDeleteTask = null }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("删除", {
                delTask?.let { onDeleteTask(it.id) }
                confirmDeleteTask = null
            }, GlasmioAlertButtonRole.Destructive),
        ),
    )

    val delExam = confirmDeleteExam
    GlasmioAlertDialog(
        visible = delExam != null,
        onDismissRequest = { confirmDeleteExam = null },
        title = "删除自定义考试？",
        message = "确定删除「${delExam?.course.orEmpty()}」吗？",
        buttons = listOf(
            GlasmioAlertButtonSpec("取消", { confirmDeleteExam = null }, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec("删除", {
                delExam?.let { onDeleteCustomExam(it.id) }
                confirmDeleteExam = null
            }, GlasmioAlertButtonRole.Destructive),
        ),
    )

    // Always-mounted sheets driven by visible flag so spring open/close & swipe-dismiss run smoothly
    ExamFormSheet(
        visible = showExamForm,
        initial = editingExam,
        onDismiss = { showExamForm = false },
        onSave = { exam ->
            onSaveCustomExam(exam)
            showExamForm = false
        },
    )

    TaskFormSheet(
        visible = showTaskForm,
        initial = editingTask,
        onDismiss = { showTaskForm = false },
        onSave = { id, title, course, dueDate, dueTime, note, milestones ->
            onSaveTask(id, title, course, dueDate, dueTime, note, milestones)
            showTaskForm = false
        },
    )
}

@Composable
private fun ExamCardItem(
    exam: ExamRecord,
    nowMs: Long,
    uiOpacity: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onCopy: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    val cd = remember(exam, nowMs) { ExamDomain.examCountdown(exam, nowMs) }
    val badgeBg = when {
        cd.ended -> colors.secondaryContent.copy(alpha = 0.14f)
        cd.days != null && cd.days <= 1 -> colors.destructive.copy(alpha = 0.18f)
        else -> colors.accent.copy(alpha = 0.16f)
    }
    val badgeFg = when {
        cd.ended -> colors.secondaryContent
        cd.days != null && cd.days <= 1 -> colors.destructive
        else -> colors.accent
    }

    FrostedContentCard(
        cornerRadius = 20.dp,
        uiOpacityPercent = uiOpacity,
        modifier = Modifier.fillMaxWidth(),
        onClick = onToggleExpand,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(exam.course, style = GlasmioTheme.typography.titleMedium, color = colors.content, fontWeight = FontWeight.SemiBold)
                    if (exam.source == "custom") {
                        StatusPill("自定义", colors.accent.copy(alpha = 0.14f), colors.accent)
                    }
                }
                StatusPill(cd.label, badgeBg, badgeFg)
            }
            Text(
                text = listOf(exam.dateLabel, exam.time, exam.location).filter { it.isNotEmpty() }.joinToString(" · "),
                style = GlasmioTheme.typography.bodySmall,
                color = colors.secondaryContent,
            )

            if (expanded) {
                Spacer(Modifier.height(4.dp))
                if (exam.campus.isNotEmpty()) DetailInfoRow("校区", exam.campus)
                if (exam.form.isNotEmpty()) DetailInfoRow("形式", exam.form)
                if (exam.teachers.isNotEmpty()) DetailInfoRow("监考", exam.teachers)
                if (exam.paperNo.isNotEmpty()) DetailInfoRow("试卷号", exam.paperNo)
                if (exam.arrangementType.isNotEmpty()) DetailInfoRow("类型", exam.arrangementType)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    FastActionButton(onClick = onCopy, modifier = Modifier.weight(1f)) { Text("复制考场") }
                    onEdit?.let { FastActionButton(onClick = it, modifier = Modifier.weight(1f)) { Text("编辑") } }
                    onDelete?.let { FastActionButton(onClick = it, destructive = true, modifier = Modifier.weight(1f)) { Text("删除") } }
                }
            }
        }
    }
}

@Composable
private fun TaskCardItem(
    task: TaskRecord,
    nowMs: Long,
    uiOpacity: Int,
    onToggleDone: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = GlasmioTheme.colors
    val cd = remember(task, nowMs) { TaskDomain.taskCountdown(task, nowMs) }
    val badgeBg = when (cd.level) {
        "urgent" -> colors.destructive.copy(alpha = 0.18f)
        "soon" -> Color(0x28F59E0B)
        "done" -> colors.secondaryContent.copy(alpha = 0.14f)
        else -> colors.accent.copy(alpha = 0.15f)
    }
    val badgeFg = when (cd.level) {
        "urgent" -> colors.destructive
        "soon" -> Color(0xFFD97706)
        "done" -> colors.secondaryContent
        else -> colors.accent
    }

    FrostedContentCard(
        cornerRadius = 20.dp,
        uiOpacityPercent = uiOpacity,
        modifier = Modifier.fillMaxWidth(),
        onClick = onEdit,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(ContinuousRoundedRectangle(999.dp))
                        .background(if (task.done) colors.accent else colors.secondaryContent.copy(alpha = 0.18f))
                        .clickable(onClick = onToggleDone),
                    contentAlignment = Alignment.Center,
                ) {
                    if (task.done) SfIcon("checkmark", "已完成", size = 14.dp, tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = GlasmioTheme.typography.titleMedium,
                        color = if (task.done) colors.secondaryContent else colors.content,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
                    )
                    Text(
                        text = listOf(
                            "截止 ${task.dueDate.drop(5)} ${task.dueTime}",
                            task.course,
                        ).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = GlasmioTheme.typography.bodySmall,
                        color = colors.secondaryContent,
                    )
                }
                StatusPill(cd.label, badgeBg, badgeFg)
            }

            if (task.note.isNotEmpty()) {
                Text(task.note, style = GlasmioTheme.typography.bodySmall, color = colors.secondaryContent)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = TaskDomain.milestoneSummaryLabel(task.milestones),
                    fontSize = 11.sp,
                    color = colors.secondaryContent,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!task.done) {
                        Text(
                            text = if (task.pinnedToIsland) "取消上岛" else "上岛盯办",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accent,
                            modifier = Modifier.clickable(onClick = onTogglePin),
                        )
                    }
                    Text(
                        text = "删除",
                        fontSize = 12.sp,
                        color = colors.destructive,
                        modifier = Modifier.clickable(onClick = onDelete),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickDateChips(
    selectedDate: String,
    onSelectDate: (String) -> Unit,
) {
    val colors = GlasmioTheme.colors
    val today = remember { LocalDate.now() }
    val presets = remember(today) {
        listOf(
            "今天" to ScheduleDomain.localDateKey(today),
            "明天" to ScheduleDomain.localDateKey(today.plusDays(1)),
            "3天后" to ScheduleDomain.localDateKey(today.plusDays(3)),
            "7天后" to ScheduleDomain.localDateKey(today.plusDays(7)),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        presets.forEach { (label, key) ->
            val active = selectedDate.trim() == key
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(ContinuousRoundedRectangle(999.dp))
                    .background(if (active) colors.accent else colors.secondaryContent.copy(alpha = 0.15f))
                    .clickable { onSelectDate(key) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (active) Color.White else colors.content)
            }
        }
    }
}

@Composable
private fun ExamFormSheet(
    visible: Boolean,
    initial: ExamRecord?,
    onDismiss: () -> Unit,
    onSave: (ExamRecord) -> Unit,
) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    val todayKey = remember { ScheduleDomain.localDateKey(LocalDate.now()) }
    var course by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(todayKey) }
    var time by remember { mutableStateOf("09:00-11:00") }
    var location by remember { mutableStateOf("") }
    var campus by remember { mutableStateOf("") }
    var teachers by remember { mutableStateOf("") }
    var errorHint by remember { mutableStateOf("") }

    LaunchedEffect(visible, initial) {
        if (visible) {
            course = initial?.course.orEmpty()
            date = initial?.date?.ifBlank { todayKey } ?: todayKey
            time = initial?.time?.ifBlank { "09:00-11:00" } ?: "09:00-11:00"
            location = initial?.location.orEmpty()
            campus = initial?.campus.orEmpty()
            teachers = initial?.teachers.orEmpty()
            errorHint = ""
        }
    }

    GlasmioBottomSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        topBar = {
            GlasmioSheetTopToolbar(
                title = if (initial == null) "添加自定义考试" else "编辑考试",
                actions = { GlasmioSheetToolbarButton(onClick = onDismiss) { SfIcon("xmark", "关闭") } },
            )
        },
    ) {
        SheetBodyColumn(scrollable = true, verticalSpacing = 12.dp) {
            GroupedFormSection {
                LabeledTextFieldRow(
                    label = "考试科目 *",
                    value = course,
                    onValueChange = { course = it; errorHint = "" },
                    placeholder = "如：工程热力学（期末）",
                )
            }

            QuickDateChips(selectedDate = date, onSelectDate = { date = it; errorHint = "" })

            GroupedFormSection {
                LabeledTextFieldRow(
                    label = "考试日期 *",
                    value = date,
                    onValueChange = { date = it; errorHint = "" },
                    placeholder = "YYYY-MM-DD",
                    trailingActionText = "选日期",
                    onTrailingAction = { showNativeDatePicker(context, date) { date = it; errorHint = "" } },
                )
                LabeledFormDivider()
                LabeledTextFieldRow(
                    label = "考试时段",
                    value = time,
                    onValueChange = { time = it },
                    placeholder = "09:00-11:00",
                    trailingActionText = "选时段",
                    onTrailingAction = { showNativeTimeRangePicker(context, time) { time = it } },
                )
            }

            GroupedFormSection {
                LabeledTextFieldRow(
                    label = "考场教室",
                    value = location,
                    onValueChange = { location = it },
                    placeholder = "如：教4-207",
                )
                LabeledFormDivider()
                LabeledTextFieldRow(
                    label = "校区（可选）",
                    value = campus,
                    onValueChange = { campus = it },
                    placeholder = "如：大学城校区",
                )
                LabeledFormDivider()
                LabeledTextFieldRow(
                    label = "监考 / 备注（可选）",
                    value = teachers,
                    onValueChange = { teachers = it },
                    placeholder = "闭卷 / 允许带计算器等",
                )
            }

            if (errorHint.isNotEmpty()) {
                Text(errorHint, color = colors.destructive, style = GlasmioTheme.typography.bodySmall)
            }

            FastActionButton(
                onClick = {
                    val trimmedCourse = course.trim()
                    val trimmedDate = date.trim()
                    when {
                        trimmedCourse.isEmpty() -> errorHint = "请填写考试科目名称"
                        ScheduleDomain.parseDateKey(trimmedDate) == null -> errorHint = "日期格式应为 YYYY-MM-DD（如 $todayKey）"
                        else -> onSave(
                            ExamRecord(
                                id = initial?.id.orEmpty(),
                                course = trimmedCourse,
                                date = trimmedDate,
                                time = time.trim(),
                                location = location.trim(),
                                campus = campus.trim(),
                                teachers = teachers.trim(),
                                source = "custom",
                            )
                        )
                    }
                },
                prominent = true,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("保存考试")
            }
        }
    }
}

@Composable
private fun TaskFormSheet(
    visible: Boolean,
    initial: TaskRecord?,
    onDismiss: () -> Unit,
    onSave: (String?, String, String, String, String, String, List<String>) -> Unit,
) {
    val context = LocalContext.current
    val colors = GlasmioTheme.colors
    val todayKey = remember { ScheduleDomain.localDateKey(LocalDate.now()) }
    var title by remember { mutableStateOf("") }
    var course by remember { mutableStateOf("") }
    var dueDate by remember { mutableStateOf(todayKey) }
    var dueTime by remember { mutableStateOf("23:59") }
    var note by remember { mutableStateOf("") }
    var milestones by remember { mutableStateOf(TaskDomain.TASK_MILESTONES) }
    var errorHint by remember { mutableStateOf("") }

    LaunchedEffect(visible, initial) {
        if (visible) {
            title = initial?.title.orEmpty()
            course = initial?.course.orEmpty()
            dueDate = initial?.dueDate?.ifBlank { todayKey } ?: todayKey
            dueTime = initial?.dueTime?.ifBlank { "23:59" } ?: "23:59"
            note = initial?.note.orEmpty()
            milestones = initial?.milestones ?: TaskDomain.TASK_MILESTONES
            errorHint = ""
        }
    }

    GlasmioBottomSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        topBar = {
            GlasmioSheetTopToolbar(
                title = if (initial == null) "新建事项 DDL" else "编辑事项",
                actions = { GlasmioSheetToolbarButton(onClick = onDismiss) { SfIcon("xmark", "关闭") } },
            )
        },
    ) {
        SheetBodyColumn(scrollable = true, verticalSpacing = 12.dp) {
            GroupedFormSection {
                LabeledTextFieldRow(
                    label = "事项名称 *",
                    value = title,
                    onValueChange = { title = it; errorHint = "" },
                    placeholder = "如：提交实验报告",
                )
                LabeledFormDivider()
                LabeledTextFieldRow(
                    label = "关联课程（可选）",
                    value = course,
                    onValueChange = { course = it },
                    placeholder = "如：制冷原理",
                )
            }

            QuickDateChips(selectedDate = dueDate, onSelectDate = { dueDate = it; errorHint = "" })

            GroupedFormSection {
                LabeledTextFieldRow(
                    label = "截止日期 *",
                    value = dueDate,
                    onValueChange = { dueDate = it; errorHint = "" },
                    placeholder = "YYYY-MM-DD",
                    trailingActionText = "选日期",
                    onTrailingAction = { showNativeDatePicker(context, dueDate) { dueDate = it; errorHint = "" } },
                )
                LabeledFormDivider()
                LabeledTextFieldRow(
                    label = "截止时间",
                    value = dueTime,
                    onValueChange = { dueTime = it },
                    placeholder = "23:59",
                    trailingActionText = "选时间",
                    onTrailingAction = { showNativeTimePicker(context, dueTime) { dueTime = it } },
                )
                LabeledFormDivider()
                LabeledTextFieldRow(
                    label = "备注（可选）",
                    value = note,
                    onValueChange = { note = it },
                    placeholder = "提交平台或要求说明",
                )
            }

            Text("静默早间提醒节点（开启任一项同时激活 2 小时冲刺提醒）", style = GlasmioTheme.typography.labelSmall, color = colors.secondaryContent)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val labels = listOf("7d" to "7天前", "3d" to "3天前", "1d" to "1天前", "0d" to "当天")
                labels.forEach { (key, label) ->
                    val selected = key in milestones
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(ContinuousRoundedRectangle(12.dp))
                            .background(if (selected) colors.accent else colors.secondaryContent.copy(alpha = 0.14f))
                            .clickable {
                                milestones = if (selected) milestones - key else (milestones + key)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (selected) Color.White else colors.content)
                    }
                }
            }

            if (errorHint.isNotEmpty()) {
                Text(errorHint, color = colors.destructive, style = GlasmioTheme.typography.bodySmall)
            }

            FastActionButton(
                onClick = {
                    val trimmedTitle = title.trim()
                    val trimmedDate = dueDate.trim()
                    when {
                        trimmedTitle.isEmpty() -> errorHint = "请填写事项名称"
                        ScheduleDomain.parseDateKey(trimmedDate) == null -> errorHint = "截止日期格式应为 YYYY-MM-DD"
                        else -> onSave(initial?.id, trimmedTitle, course.trim(), trimmedDate, dueTime.trim(), note.trim(), milestones)
                    }
                },
                prominent = true,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("保存事项")
            }
        }
    }
}
