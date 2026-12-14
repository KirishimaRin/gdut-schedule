package edu.gdut.schedule.domain

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ExamDomainTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun ms(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun examJson(overrides: Map<String, Any?> = emptyMap()): JSONObject {
        val base = linkedMapOf<String, Any?>(
            "kcmc" to "数字图像处理",
            "ksrq" to "2026-11-03",
            "kssj" to "09:00--11:00",
            "kscdmc" to "教2-527",
            "jkteaxms" to "何家峰",
        )
        base.putAll(overrides)
        return JSONObject(base)
    }

    @Test
    fun parsesFormatsAndSortsUpcomingAndEnded() {
        assertEquals("2026-11-03", ExamDomain.parseExamDate("2026年11月3日"))
        assertEquals("2026-11-03", ExamDomain.parseExamDate("20261103"))
        assertEquals("", ExamDomain.parseExamDate("2026-02-31"))
        assertEquals("09:00-11:00", ExamDomain.normalizeExamTime("9：00 至 11：00"))
        assertEquals("09:00-11:00", ExamDomain.normalizeExamTime("0900--1100"))
        assertEquals("14:30", ExamDomain.normalizeExamTime("14:30"))

        val now = ms(2026, 10, 29, 12, 0)
        val sorted = ExamDomain.normalizeExams(
            listOf(
                examJson(mapOf("kcmc" to "已结束较早", "ksrq" to "2026-10-20")),
                examJson(mapOf("kcmc" to "即将第二场", "ksrq" to "2026-11-05")),
                examJson(mapOf("kcmc" to "即将第一场", "ksrq" to "2026-10-30")),
                examJson(mapOf("kcmc" to "已结束较近", "ksrq" to "2026-10-25")),
            ),
            now,
            zone,
        )
        assertEquals(listOf("即将第一场", "即将第二场", "已结束较近", "已结束较早"), sorted.map { it.course })
    }

    @Test
    fun mapsPeriodOverlapAndBuildsReminders() {
        assertEquals(PeriodRange(1, 2), ExamDomain.examPeriodRange(ExamRecord("1", "A", time = "08:30-10:05")))
        assertEquals(PeriodRange(5, 7), ExamDomain.examPeriodRange(ExamRecord("2", "B", time = "14:30-16:30")))
        assertNull(ExamDomain.examPeriodRange(ExamRecord("3", "C", time = "12:10-13:20")))

        val now = ms(2026, 10, 29, 12, 0)
        val exams = ExamDomain.normalizeExams(
            listOf(examJson(mapOf("kcmc" to "通信原理", "ksrq" to "2026-11-03", "kssj" to "16:00--18:00", "kscdmc" to "教3-101"))),
            now,
            zone,
        )
        val events = ExamDomain.buildExamReminderEvents(exams, now, leadMinutes = 30, zone = zone)
        assertEquals(2, events.size)
        assertEquals("exam-day", events[0].kind)
        assertEquals(ms(2026, 11, 2, 16, 0), events[0].notifyAt)
        assertEquals("exam-soon", events[1].kind)
        assertEquals(ms(2026, 11, 3, 15, 30), events[1].notifyAt)
        assertEquals("30分钟后开考", events[1].chipRight)

        val singleTime = ExamDomain.normalizeCustomExams(
            listOf(JSONObject(mapOf("id" to "s1", "course" to "电路分析", "date" to "2026-11-03", "time" to "09:00", "location" to "教1-101"))),
            ms(2026, 11, 3, 9, 0),
            zone,
        )[0]
        assertNull(singleTime.endAt)
        assertFalse(ExamDomain.examCountdown(singleTime, ms(2026, 11, 3, 9, 1), zone).ended)
        assertTrue(ExamDomain.buildExamReminderEvents(listOf(singleTime), ms(2026, 11, 3, 9, 2), zone = zone).size == 1)
    }
}
