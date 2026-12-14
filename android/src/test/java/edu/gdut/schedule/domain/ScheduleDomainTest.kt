package edu.gdut.schedule.domain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ScheduleDomainTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun courseJson(overrides: Map<String, Any?> = emptyMap()): JSONObject {
        val base = linkedMapOf<String, Any?>(
            "dgksdm" to "3409770",
            "kcmc" to "数字图像处理",
            "teaxms" to "何家峰",
            "xq" to "1",
            "jcdm2" to "01,02",
            "zc" to "9",
            "jxcdmc" to "教2-527",
            "jxbmc" to "信息工程24(1)",
            "jxhjmc" to "理论教学",
            "sknrjj" to "3-3 直方图处理",
        )
        base.putAll(overrides)
        return JSONObject(base)
    }

    @Test
    fun repairsUnescapedQuotesInApiText() {
        val raw = """[[{"name":"坚持"一国两制"方针"}],[]]"""
        assertEquals("""[[{"name":"坚持\"一国两制\"方针"}],[]]""", ScheduleDomain.repairJson(raw))
        val parsed = ScheduleDomain.parseApiResponse(raw)
        assertEquals("""坚持"一国两制"方针""", parsed.getJSONArray(0).getJSONObject(0).getString("name"))
    }

    @Test
    fun parsesEveryPeriodFormatAndUnionsFields() {
        assertEquals(listOf(1, 2), ScheduleDomain.parsePeriods("01,02"))
        assertEquals(listOf(1, 2, 3, 4), ScheduleDomain.parsePeriods(null, "1-4"))
        assertEquals(listOf(1, 2, 3, 4), ScheduleDomain.parsePeriods("01020304"))
        assertEquals(listOf(1, 2, 3, 4), ScheduleDomain.parsePeriods("1，2；3至4"))
        assertEquals(listOf(8, 9, 10), ScheduleDomain.parsePeriods("8910"))

        val merged = ScheduleDomain.normalizeCourses(listOf(courseJson(mapOf("jcdm2" to "01,02", "jcdm" to "03,04"))))
        assertEquals(listOf(1, 2, 3, 4), merged[0].periods)
    }

    @Test
    fun mergesTouchingPeriodsOrderIndependentlyButNotAcrossLunchOrRooms() {
        val outOfOrder = ScheduleDomain.normalizeCourses(
            listOf(
                courseJson(mapOf("dgksdm" to "p1", "jcdm2" to "05,06")),
                courseJson(mapOf("dgksdm" to "p3", "jcdm2" to "08")),
                courseJson(mapOf("dgksdm" to "p2", "jcdm2" to "07")),
            )
        )
        assertEquals(1, outOfOrder.size)
        assertEquals(listOf(5, 6, 7, 8), outOfOrder[0].periods)

        val acrossLunch = ScheduleDomain.normalizeCourses(
            listOf(
                courseJson(mapOf("dgksdm" to "am", "jcdm2" to "03,04")),
                courseJson(mapOf("dgksdm" to "pm", "jcdm2" to "05,06")),
            )
        )
        assertEquals(2, acrossLunch.size)

        val diffRooms = ScheduleDomain.normalizeCourses(
            listOf(
                courseJson(mapOf("dgksdm" to "r1", "jcdm2" to "01,02", "jxcdmc" to "教2-527")),
                courseJson(mapOf("dgksdm" to "r2", "jcdm2" to "03,04", "jxcdmc" to "工学楼")),
            )
        )
        assertEquals(2, diffRooms.size)
    }

    @Test
    fun detectsCurrentWeekAndNearestGapWeek() {
        val courses = ScheduleDomain.normalizeCourses(listOf(courseJson(mapOf("zc" to "1")), courseJson(mapOf("zc" to "16"))))
        val anchor = WeekAnchor(9, LocalDate.of(2026, 10, 26))
        assertEquals(16, ScheduleDomain.detectCurrentWeek(courses, LocalDate.of(2026, 12, 22), anchor))

        val fullTerm = ScheduleDomain.normalizeCourses((1..18).map { courseJson(mapOf("zc" to it.toString())) })
        assertEquals(9, ScheduleDomain.detectCurrentWeek(fullTerm, LocalDate.of(2026, 10, 27), null))
    }

    @Test
    fun customRulesExpansionHidingAndConflicts() {
        val anchor = WeekAnchor(9, LocalDate.of(2026, 10, 26))
        val school = ScheduleDomain.normalizeCourses(listOf(courseJson(mapOf("dgksdm" to "s1", "zc" to "10", "xq" to "1", "jcdm2" to "01,02", "kcmc" to "学校课程"))))
        val key = ScheduleDomain.buildVisibleCourseOccurrences(school, emptyList(), emptySet(), anchor)[0].schoolOccurrenceKey

        val weekly = CustomCourseRule(
            id = "w1",
            name = "每周调课",
            room = "教1-201",
            startDate = "2026-11-03",
            endDate = "2026-11-17",
            repeat = true,
            startPeriod = 5,
            endPeriod = 6,
            excludedDates = listOf("2026-11-10"),
        )
        val expanded = ScheduleDomain.expandCustomCourseRule(weekly, anchor)
        assertEquals(listOf("2026-11-03", "2026-11-17"), expanded.map { it.dateKey })

        val replacement = CustomCourseRule(
            id = "rep",
            name = "替代课程",
            startDate = "2026-11-02",
            endDate = "2026-11-02",
            repeat = false,
            startPeriod = 1,
            endPeriod = 2,
        )
        assertEquals(1, ScheduleDomain.findCustomCourseConflicts(replacement, school, emptyList(), anchor).size)
        assertEquals(0, ScheduleDomain.findCustomCourseConflicts(replacement, school, emptyList(), anchor, setOf(key)).size)
    }

    @Test
    fun buildsCourseAndWeekendReminders() {
        val anchor = WeekAnchor(9, LocalDate.of(2026, 10, 26))
        val courses = ScheduleDomain.normalizeCourses(
            listOf(
                courseJson(mapOf("dgksdm" to "a", "zc" to "9", "xq" to "1", "jcdm2" to "06", "kcmc" to "通信原理")),
                courseJson(mapOf("dgksdm" to "sat", "zc" to "9", "xq" to "6", "jcdm2" to "01,02", "kcmc" to "周六课")),
                courseJson(mapOf("dgksdm" to "sun", "zc" to "9", "xq" to "7", "jcdm2" to "05,06", "kcmc" to "周日课")),
            )
        )
        val focus = ScheduleDomain.buildCourseEvents(courses, anchor, ms(2026, 10, 26, 12, 0), leadMinutes = 30, afterStartMinutes = 5, zone = zone)
        assertEquals(ms(2026, 10, 26, 14, 40), focus[0].startAt)
        assertEquals(ms(2026, 10, 26, 14, 10), focus[0].notifyAt)

        val weekend = ScheduleDomain.buildDailyCourseReminderEvents(courses, anchor, ms(2026, 10, 30, 12, 0), days = 1, zone = zone)
        assertEquals(1, weekend.size)
        assertEquals("周末 2 门课", weekend[0].chipLeft)
        assertTrue(weekend[0].content.contains("周六\n上午 1-2节 · 周六课"))
        assertTrue(weekend[0].content.contains("周日\n下午 5-6节 · 周日课"))
    }

    @Test
    fun buildsCalendarSyncAndRfc5545FoldedIcs() {
        val courses = ScheduleDomain.normalizeCourses(
            listOf(
                courseJson(
                    mapOf(
                        "dgksdm" to "long-1",
                        "zc" to "1",
                        "xq" to "1",
                        "jcdm2" to "01,02",
                        "kcmc" to "非常长的一门测试课程名称用于验证日历折行是否严格不超过七十五字节",
                    )
                ),
                courseJson(mapOf("dgksdm" to "long-1", "zc" to "1", "xq" to "3", "jcdm2" to "05,06")),
            )
        )
        val ics = ScheduleDomain.toIcs(courses, LocalDate.of(2026, 10, 26), courseLeadMinutes = 0, includeAlarms = true, zone = zone)
        assertTrue(ics.contains("DTSTART:20261026T003000Z"))
        assertTrue(ics.contains("DTEND:20261026T020500Z"))
        assertTrue(ics.contains("TRIGGER:-PT0M"))
        val lines = ics.split("\r\n")
        assertTrue(lines.any { it.startsWith(" ") })
        for (line in lines) {
            assertTrue("Line exceeded 75 octets: $line", line.toByteArray(StandardCharsets.UTF_8).size <= 75)
        }
        val uids = Regex("^UID:(.+)$", RegexOption.MULTILINE).findAll(ics).map { it.groupValues[1] }.toList()
        assertEquals(2, uids.size)
        assertNotEquals(uids[0], uids[1])

        // Overdue task gets no bogus TRIGGER:-PT0M VALARM
        val overdueTask = TaskDomain.createTaskRecord("t-old", "已逾期任务", dueDate = "2026-01-01", dueTime = "10:00", zone = zone)!!
        val taskIcs = ScheduleDomain.toIcs(emptyList(), tasks = listOf(overdueTask), nowMs = ms(2026, 10, 26, 12, 0), zone = zone)
        assertFalse(taskIcs.contains("BEGIN:VALARM"))
    }
}
