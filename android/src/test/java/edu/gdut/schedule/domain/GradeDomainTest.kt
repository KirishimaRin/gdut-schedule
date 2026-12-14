package edu.gdut.schedule.domain

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeDomainTest {
    private fun row(overrides: Map<String, Any?> = emptyMap()): JSONObject {
        val base = linkedMapOf<String, Any?>(
            "kcmc" to "数字图像处理",
            "zcj" to "92",
            "cjjd" to "4.2",
            "xf" to "3.0",
            "zxs" to "48",
            "xnxqdm" to "202601",
            "xnxqmc" to "2026-2027 学年 第一学期",
            "xdfsmc" to "必修",
            "kcdlmc" to "专业教育",
            "kcflmc" to "专业课",
            "ksxzmc" to "考试",
            "cjfsmc" to "百分制",
        )
        base.putAll(overrides)
        return JSONObject(base)
    }

    @Test
    fun parsesDecimalsInactiveAndCrossTermRetakes() {
        val grades = GradeDomain.normalizeGrades(
            listOf(
                row(mapOf("kcmc" to "实验课", "cjjd" to ".8", "xf" to ".5")),
                row(mapOf("kcmc" to "全角小数", "cjjd" to "３．５", "xf" to "１．５")),
                row(mapOf("kcmc" to "文字含数字", "cjjd" to "补考2次", "xf" to "2.0")),
            )
        )
        assertEquals(0.8, grades[0].gpa!!, 1e-6)
        assertEquals(0.5, grades[0].credit!!, 1e-6)
        assertEquals(3.5, grades[1].gpa!!, 1e-6)
        assertNull(grades[2].gpa)

        val retakeGrades = GradeDomain.normalizeGrades(
            listOf(
                row(mapOf("kcmc" to "高等数学", "xnxqdm" to "202501", "zcj" to "45", "cjjd" to "0.0", "xf" to "4.0", "xdfsmc" to "初修", "kcdlmc" to "学科基础必修")),
                row(mapOf("kcmc" to "高等数学", "xnxqdm" to "202502", "zcj" to "82", "cjjd" to "3.2", "xf" to "4.0", "xdfsmc" to "重修", "kcdlmc" to "学科基础必修")),
                row(mapOf("kcmc" to "大学体育", "xnxqdm" to "202501", "zcj" to "90", "cjjd" to "4.0", "xf" to "1.0", "xdfsmc" to "必修")),
                row(mapOf("kcmc" to "大学体育", "xnxqdm" to "202502", "zcj" to "85", "cjjd" to "3.5", "xf" to "1.0", "xdfsmc" to "必修")),
            )
        )
        val summary = GradeDomain.summarizeGradeData(retakeGrades)
        assertEquals(3, summary.cumulative.includedCount)
        assertEquals(6.0, summary.cumulative.credits, 1e-6)

        // P1 fix: retaken required course with studyMode="重修" and courseCategory="学科基础必修" is classified as required!
        val requiredOnly = GradeDomain.filterGradesByNature(retakeGrades, GradeNatureFilter.REQUIRED)
        assertEquals(4, requiredOnly.size)
        val reqSummary = GradeDomain.summarizeGradeData(requiredOnly)
        assertEquals(3, reqSummary.cumulative.includedCount)
        assertEquals((3.2 * 4 + 4.0 * 1 + 3.5 * 1) / 6.0, reqSummary.cumulative.gpa!!, 1e-6)
    }

    @Test
    fun estimatesScoreAndGpaFromSplitsWhenHidden() {
        val payload = JSONObject().put(
            "rows",
            JSONArray(
                listOf(
                    row(
                        mapOf(
                            "cjdm" to "U1",
                            "kcmc" to "现代通信网",
                            "zcj" to "未评教",
                            "cjjd" to "0",
                            "xf" to "2.0",
                            "cj1" to "96", "bl1" to "20",
                            "cj2" to "95", "bl2" to "20",
                            "cj4" to "80", "bl4" to "60",
                        )
                    ),
                    row(
                        mapOf(
                            "cjdm" to "U2",
                            "kcmc" to "数字图像处理",
                            "zcj" to "92",
                            "cjjd" to "",
                            "xf" to "3.0",
                            "_scoreSource" to "apply",
                        )
                    ),
                    row(
                        mapOf(
                            "cjdm" to "U3",
                            "kcmc" to "编译原理",
                            "zcj" to "",
                            "cjjd" to "",
                            "xf" to "3.0",
                            "cj1" to "90", "bl1" to "30",
                        )
                    ),
                )
            )
        ).put("total", 3)

        val parsed = GradeDomain.parseGradeResponse(payload.toString())
        val (est, apply, partial) = parsed.grades
        assertEquals("86", est.score)
        assertEquals("estimated", est.scoreSource)
        assertEquals(3.6, est.gpa!!, 1e-6)
        assertTrue(est.gpaEstimated)

        assertEquals("92", apply.score)
        assertEquals(4.2, apply.gpa!!, 1e-6)
        assertTrue(apply.gpaEstimated)

        assertEquals("", partial.score)
        assertNull(partial.gpa)
    }
}
