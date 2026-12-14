package edu.gdut.schedule.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

object TaskDomain {
    val TASK_MILESTONES = listOf("7d", "3d", "1d", "0d")

    private val MILESTONE_DAYS = mapOf(
        "7d" to 7L,
        "3d" to 3L,
        "1d" to 1L,
        "0d" to 0L,
    )
    private val MILESTONE_LABELS = mapOf(
        "7d" to "7天前",
        "3d" to "3天前",
        "1d" to "1天前",
        "0d" to "当天",
    )

    private const val NODE_DISPLAY_MS = 30 * 60_000L
    private const val SPRINT_LEAD_MS = 2 * 60 * 60_000L
    private const val SPRINT_AFTER_MS = 5 * 60_000L
    private val CLOCK_REGEX = Regex("""^(\d{1,2}):(\d{2})$""")

    private fun cleanText(value: String?): String =
        value.orEmpty().replace(Regex("""\s+"""), " ").trim()

    data class ParsedClock(val hour: Int, val minute: Int, val label: String)

    fun parseClock(raw: String?): ParsedClock? {
        val m = CLOCK_REGEX.matchEntire(raw.orEmpty().trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        if (h !in 0..23 || min !in 0..59) return null
        return ParsedClock(h, min, "${h.toString().padStart(2, '0')}:${min.toString().padStart(2, '0')}")
    }

    fun normalizeMilestones(list: List<String>?): List<String> {
        if (list == null) return TASK_MILESTONES
        return TASK_MILESTONES.filter { it in list }
    }

    fun createTaskRecord(
        id: String? = null,
        title: String,
        course: String = "",
        dueDate: String,
        dueTime: String = "23:59",
        note: String = "",
        milestones: List<String>? = null,
        done: Boolean = false,
        doneAt: Long? = null,
        pinnedToIsland: Boolean = false,
        createdAt: Long = System.currentTimeMillis(),
        updatedAt: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): TaskRecord? {
        val cleanTitle = cleanText(title)
        val dateObj = ScheduleDomain.parseDateKey(dueDate) ?: return null
        if (cleanTitle.isEmpty()) return null
        val clock = parseClock(dueTime.ifBlank { "23:59" }) ?: ParsedClock(23, 59, "23:59")
        val canonicalDate = ScheduleDomain.localDateKey(dateObj)
        val dueAt = dateObj.atTime(clock.hour, clock.minute).atZone(zone).toInstant().toEpochMilli()

        return TaskRecord(
            id = cleanText(id).ifEmpty { "task-${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(5)}" },
            title = cleanTitle,
            course = cleanText(course),
            dueDate = canonicalDate,
            dueTime = clock.label,
            dueAt = dueAt,
            note = cleanText(note),
            milestones = normalizeMilestones(milestones),
            done = done,
            doneAt = if (done) doneAt else null,
            pinnedToIsland = pinnedToIsland && !done,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    fun normalizeTasks(records: List<TaskRecord>, zone: ZoneId = ZoneId.systemDefault()): List<TaskRecord> {
        val seen = HashSet<String>()
        return buildList {
            for (raw in records) {
                val normalized = createTaskRecord(
                    id = raw.id,
                    title = raw.title,
                    course = raw.course,
                    dueDate = raw.dueDate,
                    dueTime = raw.dueTime,
                    note = raw.note,
                    milestones = raw.milestones,
                    done = raw.done,
                    doneAt = raw.doneAt,
                    pinnedToIsland = raw.pinnedToIsland,
                    createdAt = raw.createdAt,
                    updatedAt = raw.updatedAt,
                    zone = zone,
                ) ?: continue
                if (seen.add(normalized.id)) add(normalized)
            }
        }
    }

    fun taskCountdown(
        task: TaskRecord,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): TaskCountdown {
        if (task.done) return TaskCountdown(done = true, overdue = false, days = null, label = "已完成", level = "done")
        val dueDate = ScheduleDomain.parseDateKey(task.dueDate)
            ?: return TaskCountdown(done = false, overdue = false, days = null, label = "待定", level = "normal")
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(today, dueDate).toInt()
        val diffMs = task.dueAt - nowMs
        if (diffMs <= 0L) {
            return TaskCountdown(done = false, overdue = true, days = days, label = "已逾期", level = "urgent")
        }
        if (days == 0) {
            val hours = max(1, ceil(diffMs / 3_600_000.0).toInt())
            return TaskCountdown(
                done = false,
                overdue = false,
                days = 0,
                label = if (diffMs <= SPRINT_LEAD_MS) "剩${hours}时" else "今天",
                level = "urgent",
            )
        }
        if (days == 1) {
            return TaskCountdown(done = false, overdue = false, days = 1, label = "明天", level = "soon")
        }
        return TaskCountdown(
            done = false,
            overdue = false,
            days = days,
            label = "剩${days}天",
            level = if (days <= 3) "soon" else "normal",
        )
    }

    fun sortTasks(tasks: List<TaskRecord>): List<TaskRecord> =
        tasks.sortedWith { left, right ->
            if (left.done != right.done) return@sortedWith if (left.done) 1 else -1
            if (left.done) {
                (right.doneAt ?: right.updatedAt).compareTo(left.doneAt ?: left.updatedAt)
            } else {
                left.dueAt.compareTo(right.dueAt)
            }
        }

    fun milestoneSummaryLabel(milestones: List<String>?): String {
        val list = normalizeMilestones(milestones)
        if (list.isEmpty()) return "仅手动上岛"
        return list.joinToString(" · ") { MILESTONE_LABELS[it] ?: it }
    }

    /** Code-point safe truncation so emoji surrogate pairs are never split. */
    fun conciseChipTitle(title: String, prefix: String = "DDL·", maxCodePoints: Int = 7): String {
        val clean = cleanText(title).replace(Regex("""\s+"""), "")
        val prefixCount = prefix.codePointCount(0, prefix.length)
        val available = max(2, maxCodePoints - prefixCount)
        val sb = StringBuilder(prefix)
        var i = 0
        var count = 0
        while (i < clean.length && count < available) {
            val cp = clean.codePointAt(i)
            sb.appendCodePoint(cp)
            i += Character.charCount(cp)
            count += 1
        }
        return sb.toString()
    }

    private fun taskDetailText(task: TaskRecord, extraLine: String = ""): String =
        listOf(
            "截止  ${task.dueDate.drop(5)} ${task.dueTime}",
            if (task.course.isNotEmpty()) "课程  ${task.course}" else "",
            if (task.note.isNotEmpty()) "备注  ${task.note}" else "",
            extraLine,
        ).filter { it.isNotEmpty() }.joinToString("\n")

    fun buildTaskReminderEvents(
        tasks: List<TaskRecord>,
        nowMs: Long = System.currentTimeMillis(),
        nodeTime: String = "09:00",
        nodeMinutes: Int = 30,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<FocusEvent> {
        val anchorClock = parseClock(nodeTime) ?: ParsedClock(9, 0, "09:00")
        val nodeDurationMs = min(120, max(5, nodeMinutes)) * 60_000L
        val events = mutableListOf<FocusEvent>()

        for (task in tasks) {
            if (task.done) continue
            val dueDate = ScheduleDomain.parseDateKey(task.dueDate) ?: continue
            val milestones = normalizeMilestones(task.milestones)
            val sprintAt = task.dueAt - SPRINT_LEAD_MS
            val sprintExpireAt = task.dueAt + SPRINT_AFTER_MS

            for (key in milestones) {
                val offsetDays = MILESTONE_DAYS[key] ?: continue
                if (key != "0d") {
                    val notifyAt = dueDate.minusDays(offsetDays)
                        .atTime(anchorClock.hour, anchorClock.minute)
                        .atZone(zone).toInstant().toEpochMilli()
                    val expireAt = min(notifyAt + nodeDurationMs, sprintAt)
                    if (notifyAt < sprintAt && expireAt > nowMs) {
                        events.add(
                            FocusEvent(
                                id = "task-${task.id}-$key",
                                taskId = task.id,
                                kind = "task-milestone",
                                silent = true,
                                title = "${task.title} · 还有 $offsetDays 天",
                                startAt = task.dueAt,
                                endAt = task.dueAt,
                                notifyAt = notifyAt,
                                expireAt = expireAt,
                                chipLeft = conciseChipTitle(task.title, "DDL·"),
                                chipRight = "剩${offsetDays}天",
                                chipBadge = task.dueTime,
                                content = taskDetailText(task, "提醒  距离截止还有 $offsetDays 天（静默上岛）"),
                            )
                        )
                    }
                } else {
                    val morningAt = dueDate
                        .atTime(anchorClock.hour, anchorClock.minute)
                        .atZone(zone).toInstant().toEpochMilli()
                    val morningExpireAt = min(morningAt + nodeDurationMs, sprintAt)
                    if (morningAt < sprintAt && morningExpireAt > nowMs) {
                        events.add(
                            FocusEvent(
                                id = "task-${task.id}-0d-am",
                                taskId = task.id,
                                kind = "task-day",
                                silent = true,
                                title = "${task.title} · 今日截止",
                                startAt = task.dueAt,
                                endAt = task.dueAt,
                                notifyAt = morningAt,
                                expireAt = morningExpireAt,
                                chipLeft = conciseChipTitle(task.title, "DDL·"),
                                chipRight = "今日截止",
                                chipBadge = task.dueTime,
                                content = taskDetailText(task, "提醒  今天截止（静默早间提示）"),
                            )
                        )
                    }
                }
            }

            if (milestones.isNotEmpty() && sprintExpireAt > nowMs) {
                events.add(
                    FocusEvent(
                        id = "task-${task.id}-2h",
                        taskId = task.id,
                        kind = "task-sprint",
                        silent = false,
                        title = "${task.title} · 即将截止",
                        startAt = task.dueAt,
                        endAt = task.dueAt,
                        notifyAt = sprintAt,
                        expireAt = sprintExpireAt,
                        chipLeft = conciseChipTitle(task.title, "剩2时·"),
                        chipRight = "最后2小时",
                        chipBadge = task.dueTime,
                        content = taskDetailText(task, "状态  距离截止不到 2 小时，完成后可点击标记"),
                    )
                )
            }
        }
        return events.sortedBy { it.notifyAt }
    }

    fun buildPinnedTaskIslandPayload(
        task: TaskRecord,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): FocusEvent? {
        if (task.done) return null
        val cd = taskCountdown(task, nowMs, zone)
        return FocusEvent(
            id = "task-pin-${task.id}",
            taskId = task.id,
            kind = "task-pin",
            silent = true,
            title = "${task.title} · 盯办中",
            startAt = task.dueAt,
            endAt = task.dueAt,
            notifyAt = nowMs,
            expireAt = max(nowMs + 12 * 3_600_000L, task.dueAt + SPRINT_AFTER_MS),
            chipLeft = conciseChipTitle(task.title, "DDL·"),
            chipRight = cd.label,
            chipBadge = task.dueTime,
            content = taskDetailText(task, "状态  手动上岛盯办中，完成后可点击标记"),
        )
    }

    /** DST-safe upcoming schedule summary for [fromMs, startOfDay + days). */
    fun buildUpcomingScheduleSummary(
        exams: List<ExamRecord>,
        tasks: List<TaskRecord>,
        fromMs: Long,
        days: Int = 7,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val fromDate = Instant.ofEpochMilli(fromMs).atZone(zone).toLocalDate()
        val startOfDayMs = fromDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val startMs = max(startOfDayMs, fromMs)
        val endMs = fromDate.plusDays(max(1, days).toLong())
            .atStartOfDay(zone).toInstant().toEpochMilli() - 1L

        val items = mutableListOf<Pair<Long, String>>()
        for (task in tasks) {
            if (task.done) continue
            if (task.dueAt < startMs || task.dueAt > endMs) continue
            val taskDate = ScheduleDomain.parseDateKey(task.dueDate) ?: continue
            val diffDays = max(0L, ChronoUnit.DAYS.between(fromDate, taskDate))
            val whenLabel = when (diffDays) {
                0L -> "今天${task.dueTime}"
                1L -> "明天"
                else -> "${diffDays}天后"
            }
            items.add(task.dueAt to "${task.title}($whenLabel)")
        }
        for (exam in exams) {
            val startAt = exam.startAt ?: continue
            if (startAt < startMs || startAt > endMs) continue
            val examDate = Instant.ofEpochMilli(startAt).atZone(zone).toLocalDate()
            val diffDays = max(0L, ChronoUnit.DAYS.between(fromDate, examDate))
            val whenLabel = when (diffDays) {
                0L -> "今天"
                1L -> "明天"
                else -> "${diffDays}天后"
            }
            items.add(startAt to "考·${exam.course}($whenLabel)")
        }
        if (items.isEmpty()) return ""
        items.sortBy { it.first }
        val preview = items.take(2).joinToString("、") { it.second }
        val extra = if (items.size > 2) " 等${items.size}项" else ""
        return "7天内日程(${items.size})：$preview$extra"
    }
}
