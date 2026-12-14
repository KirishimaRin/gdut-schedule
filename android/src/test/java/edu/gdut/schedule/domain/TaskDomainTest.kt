package edu.gdut.schedule.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TaskDomainTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun emitsMilestonesAndSprintAndPreservesEmojiSurrogates() {
        val now = ms(2026, 12, 4, 8, 0)
        val task = TaskDomain.createTaskRecord(
            id = "t-ddl",
            title = "数字图像实验报告",
            dueDate = "2026-12-12",
            dueTime = "23:59",
            milestones = listOf("7d", "3d", "1d", "0d"),
            zone = zone,
        )!!
        val events = TaskDomain.buildTaskReminderEvents(listOf(task), now, zone = zone)
        assertEquals(
            listOf("task-t-ddl-7d", "task-t-ddl-3d", "task-t-ddl-1d", "task-t-ddl-0d-am", "task-t-ddl-2h"),
            events.map { it.id },
        )
        assertTrue(events[0].silent)
        assertFalse(events[4].silent)
        assertEquals(ms(2026, 12, 12, 21, 59), events[4].notifyAt)
        assertEquals(0, TaskDomain.buildTaskReminderEvents(listOf(task.copy(done = true)), now, zone = zone).size)

        // Emoji surrogate pair safety
        val chip = TaskDomain.conciseChipTitle("📝🔥计网实验报告", "DDL·", 7)
        for (i in chip.indices) {
            val ch = chip[i]
            if (Character.isHighSurrogate(ch)) {
                assertTrue(i + 1 < chip.length && Character.isLowSurrogate(chip[i + 1]))
            }
        }
    }

    @Test
    fun buildsUpcomingSummaryAndRespectsMilestoneOff() {
        val now = ms(2026, 12, 4, 10, 0)
        val pastToday = TaskDomain.createTaskRecord("t1", "早间提交", dueDate = "2026-12-04", dueTime = "12:00", zone = zone)!!
        val tonight = TaskDomain.createTaskRecord("t2", "今晚小测", dueDate = "2026-12-04", dueTime = "23:59", zone = zone)!!
        val tomorrow = TaskDomain.createTaskRecord("t3", "离散数学作业", dueDate = "2026-12-05", dueTime = "23:59", zone = zone)!!

        val summary = TaskDomain.buildUpcomingScheduleSummary(
            exams = emptyList(),
            tasks = listOf(pastToday, tonight, tomorrow),
            fromMs = ms(2026, 12, 4, 18, 0),
            days = 7,
            zone = zone,
        )
        assertFalse(summary.contains("早间提交"))
        assertTrue(summary.contains("今晚小测(今天23:59)"))
        assertTrue(summary.contains("离散数学作业(明天)"))

        val muted = TaskDomain.createTaskRecord("t-muted", "静音", dueDate = "2026-12-10", dueTime = "23:59", milestones = emptyList(), zone = zone)!!
        assertEquals(0, TaskDomain.buildTaskReminderEvents(listOf(muted), now, zone = zone).size)
    }
}
