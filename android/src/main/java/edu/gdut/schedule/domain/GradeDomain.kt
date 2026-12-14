package edu.gdut.schedule.domain

import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

object GradeDomain {
    private val ZH_COLLATOR: Collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)

    private val ALLOWED_SPLIT_KEYS = setOf("usual", "lab", "mid", "final")

    private data class SplitSpec(val key: String, val label: String, val scoreField: String, val ratioField: String)
    private val SPLIT_SPECS = listOf(
        SplitSpec("usual", "平时", "cj1", "bl1"),
        SplitSpec("lab", "实验", "cj2", "bl2"),
        SplitSpec("mid", "期中", "cj3", "bl3"),
        SplitSpec("final", "期末卷面", "cj4", "bl4"),
    )

    private val F_COURSE = listOf("kcmc", "course")
    private val F_COURSE_CODE = listOf("kcbh", "kcdm", "courseCode")
    private val F_SCORE = listOf("zcj", "score")
    private val F_GPA = listOf("cjjd", "gpaText", "gpa")
    private val F_CREDIT = listOf("xf", "creditText", "credit")
    private val F_HOURS = listOf("zxs", "hours")
    private val F_TERM_CODE = listOf("xnxqdm", "termCode")
    private val F_TERM_NAME = listOf("xnxqmc", "termName")
    private val F_STUDY_MODE = listOf("xdfsmc", "studyMode")
    private val F_COURSE_CAT = listOf("kcdlmc", "courseCategory")
    private val F_COURSE_TYPE = listOf("kcflmc", "courseType")
    private val F_ASSESSMENT = listOf("ksxzmc", "assessmentType")
    private val F_METHOD = listOf("cjfsmc", "gradeMethod")
    private val F_EFFECTIVE = listOf("isactive", "effective")
    private val F_SCORE_CODE = listOf("cjdm", "scoreCode")
    private val F_SCORE_NOTE = listOf("cjbzmc", "scoreNote")
    private val F_NOTE = listOf("bz", "note")
    private val F_TEACHER = listOf("lcjteaxm", "teacher")
    private val F_PUBLISHED = listOf("cjsj", "publishedAt")

    private val HIDDEN_REGEX = Regex("""评教|评价|隐藏|未公开|待公布|待审核|未注册""")
    private val NUMBER_REGEX = Regex("""^[+-]?(?:\d+(?:\.\d+)?|\.\d+)$""")
    private val SIX_DIGIT_REGEX = Regex("""^\d{6}$""")
    private val TERM_LABEL_REGEX = Regex("""第[一二三四五六七八九十\d]+学期""")
    private val YEAR_REGEX = Regex("""\d{4}""")
    private val RETAKE_OR_MAKEUP_REGEX = Regex("""补考|重修|缓考""")
    private val RETAKE_REGEX = Regex("""重修""")
    private val REQUIRED_REGEX = Regex("""必修""")
    private val ELECTIVE_REGEX = Regex("""选修|任选|限选|公选""")

    private fun cleanGradeText(value: Any?): String {
        if (value == null || value === JSONObject.NULL) return ""
        if (value is JSONArray) {
            return buildList {
                for (i in 0 until value.length()) {
                    val t = cleanGradeText(value.opt(i))
                    if (t.isNotEmpty()) add(t)
                }
            }.joinToString("、")
        }
        return value.toString().replace(Regex("""\s+"""), " ").trim()
    }

    private fun lowerCaseMap(obj: JSONObject): Map<String, Any?> {
        val map = HashMap<String, Any?>(obj.length())
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k.lowercase(Locale.ROOT)] = obj.opt(k)
        }
        return map
    }

    private fun gradeField(obj: JSONObject, lower: Map<String, Any?>, aliases: List<String>): String {
        for (alias in aliases) {
            val raw = if (obj.has(alias) && !obj.isNull(alias)) obj.opt(alias)
            else lower[alias.lowercase(Locale.ROOT)]
            val text = cleanGradeText(raw)
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    fun gradeNumber(value: Any?): Double? {
        val raw = cleanGradeText(value)
        if (raw.isEmpty()) return null
        val normalized = buildString(raw.length) {
            for (ch in raw) {
                when {
                    ch in '０'..'９' -> append((ch.code - 0xFEE0).toChar())
                    ch == '．' -> append('.')
                    ch == '－' -> append('-')
                    ch == '，' || ch == ',' || ch.isWhitespace() -> Unit
                    else -> append(ch)
                }
            }
        }
        if (normalized.isEmpty() || normalized == "-" || normalized == "—") return null
        if (!NUMBER_REGEX.matches(normalized)) return null
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun isHiddenGradeScore(value: String?): Boolean {
        val text = cleanGradeText(value)
        if (text.isEmpty()) return true
        if (text == "-" || text == "--" || text == "—" || text.all { it == '*' }) return true
        return HIDDEN_REGEX.containsMatchIn(text)
    }

    fun estimateScoreFromSplits(splits: List<GradeSplit>): String? {
        val weighted = splits.filter { it.ratio != null && it.ratio.isFinite() && it.ratio > 0.0 }
        if (weighted.isEmpty()) return null
        var ratioSum = 0.0
        var weightedSum = 0.0
        for (item in weighted) {
            val num = gradeNumber(item.score) ?: return null
            val ratio = item.ratio ?: return null
            ratioSum += ratio
            weightedSum += num * ratio
        }
        val isPercent = ratioSum in 99.0..101.0
        val isDecimal = ratioSum in 0.99..1.01
        if (!isPercent && !isDecimal) return null
        val computed = max(0L, round(weightedSum / ratioSum).toLong())
        return computed.toString()
    }

    fun estimateGpaFromScore(score: String?): Double? {
        if (isHiddenGradeScore(score)) return null
        val text = cleanGradeText(score)
        val num = gradeNumber(text)
        if (num != null) {
            if (num < 60.0) return 0.0
            return min(5.0, round(((num - 50.0) / 10.0) * 100.0) / 100.0)
        }
        return when {
            text == "优秀" || text == "优" -> 4.5
            text == "良好" || text == "良" -> 3.5
            text == "中等" || text == "中" -> 2.5
            text == "及格" || text == "合格" || text == "通过" -> 1.5
            text == "不及格" || text == "不合格" || text == "未通过" || text == "缺考" || text == "作弊" -> 0.0
            else -> null
        }
    }

    private fun normalizeGradeSplits(record: JSONObject, lower: Map<String, Any?>): List<GradeSplit> {
        val existingSplits = record.optJSONArray("splits")
        if (existingSplits != null) {
            val cleaned = buildList {
                for (i in 0 until existingSplits.length()) {
                    val item = existingSplits.optJSONObject(i) ?: continue
                    val key = cleanGradeText(item.opt("key"))
                    val label = cleanGradeText(item.opt("label"))
                    val score = cleanGradeText(item.opt("score"))
                    if (key !in ALLOWED_SPLIT_KEYS || label.isEmpty() || score.isEmpty()) continue
                    val ratioNum = gradeNumber(item.opt("ratio"))
                    add(GradeSplit(key, label, score, ratioNum?.takeIf { it > 0.0 }))
                }
            }
            if (cleaned.isNotEmpty()) return cleaned
        }

        return buildList {
            for (spec in SPLIT_SPECS) {
                val rawScore = if (record.has(spec.scoreField) && !record.isNull(spec.scoreField)) {
                    record.opt(spec.scoreField)
                } else lower[spec.scoreField]
                val score = cleanGradeText(rawScore)
                if (score.isEmpty() || score == "-" || score == "—") continue
                val rawRatio = if (record.has(spec.ratioField) && !record.isNull(spec.ratioField)) {
                    record.opt(spec.ratioField)
                } else lower[spec.ratioField]
                val ratioNum = gradeNumber(cleanGradeText(rawRatio).replace("%", ""))
                add(GradeSplit(spec.key, spec.label, score, ratioNum?.takeIf { it > 0.0 }))
            }
        }
    }

    private fun termNameFromCode(code: String): String {
        if (!SIX_DIGIT_REGEX.matches(code)) return ""
        val year = code.substring(0, 4).toInt()
        val term = code.substring(4)
        val label = when (term) {
            "01" -> "第一学期"
            "02" -> "第二学期"
            "03" -> "第三学期"
            else -> "第${term}学期"
        }
        return "$year-${year + 1} 学年 $label"
    }

    private fun termLabelFromCode(code: String, termName: String): String {
        val named = TERM_LABEL_REGEX.find(cleanGradeText(termName))?.value
        if (named != null) return named
        return when {
            code.endsWith("01") -> "第一学期"
            code.endsWith("02") -> "第二学期"
            code.endsWith("03") -> "第三学期"
            else -> "学期"
        }
    }

    private fun termSortKey(code: String, termName: String): Long {
        if (SIX_DIGIT_REGEX.matches(code)) return code.toLong()
        val text = cleanGradeText(termName)
        val year = YEAR_REGEX.find(text)?.value?.toLongOrNull() ?: 0L
        val term = when {
            text.contains("第三学期") || text.contains("第3学期") -> 3L
            text.contains("第二学期") || text.contains("第2学期") -> 2L
            text.contains("第一学期") || text.contains("第1学期") -> 1L
            else -> 0L
        }
        return year * 100L + term
    }

    private fun normalizeGrade(record: JSONObject): GradeRecord? {
        val lower = lowerCaseMap(record)
        val course = gradeField(record, lower, F_COURSE)
        if (course.isEmpty()) return null

        val rawTermCode = gradeField(record, lower, F_TERM_CODE)
        val termCode = if (SIX_DIGIT_REGEX.matches(rawTermCode)) rawTermCode else ""
        val savedTermName = gradeField(record, lower, F_TERM_NAME)
        val termName = savedTermName.ifEmpty { termNameFromCode(termCode) }.ifEmpty { "学期未标注" }
        val splits = normalizeGradeSplits(record, lower)
        val rawScore = gradeField(record, lower, F_SCORE)
        val incomingSource = cleanGradeText(
            if (record.has("_scoreSource") && !record.isNull("_scoreSource")) record.opt("_scoreSource")
            else record.opt("scoreSource")
        )
        val rawScoreHidden = isHiddenGradeScore(rawScore)

        var score = rawScore
        var scoreSource = incomingSource
        if (rawScoreHidden) {
            val estimatedScore = estimateScoreFromSplits(splits)
            if (estimatedScore != null) {
                score = estimatedScore
                scoreSource = "estimated"
            }
        }

        var gpaText = if (rawScoreHidden) "" else gradeField(record, lower, F_GPA)
        var gpa = gradeNumber(gpaText)
        var gpaEstimated = record.optBoolean("gpaEstimated", false)
        if (gpa == null && (scoreSource == "apply" || scoreSource == "estimated") && !isHiddenGradeScore(score)) {
            val derivedGpa = estimateGpaFromScore(score)
            if (derivedGpa != null && derivedGpa.isFinite()) {
                gpa = derivedGpa
                val scaled10 = round(derivedGpa * 100.0) / 10.0
                gpaText = if (abs(scaled10 - round(scaled10)) < 1e-6) {
                    String.format(Locale.US, "%.1f", derivedGpa)
                } else {
                    String.format(Locale.US, "%.2f", derivedGpa)
                }
                gpaEstimated = true
            }
        }
        val creditText = gradeField(record, lower, F_CREDIT)

        return GradeRecord(
            course = course,
            courseCode = gradeField(record, lower, F_COURSE_CODE),
            score = score,
            scoreSource = scoreSource,
            gpaText = gpaText,
            gpa = gpa,
            gpaEstimated = gpaEstimated,
            creditText = creditText,
            credit = gradeNumber(creditText),
            hours = gradeField(record, lower, F_HOURS),
            termCode = termCode,
            termName = termName,
            termLabel = termLabelFromCode(termCode, termName),
            termSortKey = termSortKey(termCode, termName),
            studyMode = gradeField(record, lower, F_STUDY_MODE),
            courseCategory = gradeField(record, lower, F_COURSE_CAT),
            courseType = gradeField(record, lower, F_COURSE_TYPE),
            assessmentType = gradeField(record, lower, F_ASSESSMENT),
            gradeMethod = gradeField(record, lower, F_METHOD),
            effective = gradeField(record, lower, F_EFFECTIVE),
            scoreCode = gradeField(record, lower, F_SCORE_CODE),
            scoreNote = gradeField(record, lower, F_SCORE_NOTE),
            note = gradeField(record, lower, F_NOTE),
            teacher = gradeField(record, lower, F_TEACHER),
            publishedAt = gradeField(record, lower, F_PUBLISHED),
            splits = splits,
        )
    }

    private fun gradeDedupeKey(g: GradeRecord): String =
        if (g.scoreCode.isNotEmpty()) {
            listOf("code", g.scoreCode, g.termCode.ifEmpty { g.termName }, g.courseCode, g.course, g.assessmentType, g.studyMode, g.effective)
                .joinToString("|")
        } else {
            listOf(g.termCode.ifEmpty { g.termName }, g.courseCode, g.course, g.score, g.gpaText, g.creditText, g.assessmentType, g.studyMode, g.effective)
                .joinToString("|")
        }

    fun normalizeGrades(records: List<JSONObject>): List<GradeRecord> {
        val seen = HashSet<String>()
        return buildList {
            for (record in records) {
                val grade = normalizeGrade(record) ?: continue
                if (seen.add(gradeDedupeKey(grade))) add(grade)
            }
        }
    }

    private fun isRetakeOrMakeup(g: GradeRecord): Boolean {
        val combined = "${g.assessmentType} ${g.studyMode} ${g.scoreNote} ${g.note}"
        return RETAKE_OR_MAKEUP_REGEX.containsMatchIn(combined)
    }

    private fun isRetake(g: GradeRecord): Boolean {
        val combined = "${g.assessmentType} ${g.studyMode} ${g.scoreNote} ${g.note}"
        return RETAKE_REGEX.containsMatchIn(combined)
    }

    private data class IndexedGrade(val grade: GradeRecord, val index: Int)

    private fun pickPreferredGradeEntry(
        entries: List<IndexedGrade>,
        preferPredicate: (GradeRecord) -> Boolean,
    ): IndexedGrade {
        var best = entries.first()
        for (i in 1 until entries.size) {
            val cand = entries[i]
            val bestGpa = best.grade.gpa ?: -1.0
            val candGpa = cand.grade.gpa ?: -1.0
            if (candGpa > bestGpa) {
                best = cand
                continue
            }
            if (candGpa == bestGpa) {
                if (cand.grade.termSortKey > best.grade.termSortKey ||
                    (cand.grade.termSortKey == best.grade.termSortKey &&
                        preferPredicate(cand.grade) && !preferPredicate(best.grade))
                ) {
                    best = cand
                }
            }
        }
        return best
    }

    fun isGradeEffective(grade: GradeRecord): Boolean {
        val flag = cleanGradeText(grade.effective).lowercase(Locale.ROOT)
        return flag != "0" && flag != "false" && flag != "否"
    }

    fun gradesTowardGpa(grade: GradeRecord): Boolean =
        isGradeEffective(grade) &&
            grade.gpa != null && grade.gpa.isFinite() && grade.gpa >= 0.0 &&
            grade.credit != null && grade.credit.isFinite() && grade.credit > 0.0

    private fun selectSupersededIndexes(list: List<GradeRecord>): Set<Int> {
        val superseded = HashSet<Int>()
        val byTermCourse = LinkedHashMap<String, MutableList<IndexedGrade>>()
        list.forEachIndexed { idx, grade ->
            if (!isGradeEffective(grade)) return@forEachIndexed
            val key = "${grade.termCode.ifEmpty { grade.termName }}::${grade.course}"
            byTermCourse.getOrPut(key) { mutableListOf() }.add(IndexedGrade(grade, idx))
        }
        for (entries in byTermCourse.values) {
            if (entries.size < 2 || entries.none { isRetakeOrMakeup(it.grade) }) continue
            val best = pickPreferredGradeEntry(entries, ::isRetakeOrMakeup)
            for (e in entries) if (e.index != best.index) superseded.add(e.index)
        }

        val byCourseCredit = LinkedHashMap<String, MutableList<IndexedGrade>>()
        list.forEachIndexed { idx, grade ->
            if (idx in superseded || !isGradeEffective(grade)) return@forEachIndexed
            val creditKey = grade.credit?.let { formatGradeCredit(it) } ?: ""
            val key = "${grade.course}::$creditKey"
            byCourseCredit.getOrPut(key) { mutableListOf() }.add(IndexedGrade(grade, idx))
        }
        for (entries in byCourseCredit.values) {
            if (entries.size < 2 || entries.none { isRetake(it.grade) }) continue
            val best = pickPreferredGradeEntry(entries, ::isRetake)
            for (e in entries) if (e.index != best.index) superseded.add(e.index)
        }
        return superseded
    }

    fun calculateWeightedGpa(grades: List<GradeRecord>): GpaSummary {
        var weightedPoints = 0.0
        var credits = 0.0
        var includedCount = 0
        val superseded = selectSupersededIndexes(grades)

        grades.forEachIndexed { idx, grade ->
            if (idx in superseded || !gradesTowardGpa(grade)) return@forEachIndexed
            weightedPoints += grade.gpa!! * grade.credit!!
            credits += grade.credit
            includedCount += 1
        }
        return GpaSummary(
            gpa = if (credits > 0.0) weightedPoints / credits else null,
            credits = credits,
            includedCount = includedCount,
            excludedCount = grades.size - includedCount,
        )
    }

    private fun positiveCreditTotal(grades: List<GradeRecord>): Double {
        val superseded = selectSupersededIndexes(grades)
        var total = 0.0
        grades.forEachIndexed { idx, grade ->
            if (idx !in superseded && isGradeEffective(grade) && grade.credit != null && grade.credit > 0.0) {
                total += grade.credit
            }
        }
        return total
    }

    /**
     * Classify required vs elective.
     * Fix over JS v3.0.3.1: when studyMode is "初修"/"正常"/"重修" (contains neither 必修 nor 选修),
     * fall back to courseCategory and courseType instead of returning "other".
     */
    fun gradeNature(grade: GradeRecord): String {
        val primary = cleanGradeText(grade.studyMode)
        if (REQUIRED_REGEX.containsMatchIn(primary)) return "required"
        if (ELECTIVE_REGEX.containsMatchIn(primary)) return "elective"
        val secondary = "${cleanGradeText(grade.courseCategory)} ${cleanGradeText(grade.courseType)}"
        if (REQUIRED_REGEX.containsMatchIn(secondary)) return "required"
        if (ELECTIVE_REGEX.containsMatchIn(secondary)) return "elective"
        return "other"
    }

    fun filterGradesByNature(grades: List<GradeRecord>, mode: GradeNatureFilter): List<GradeRecord> = when (mode) {
        GradeNatureFilter.ALL -> grades
        GradeNatureFilter.REQUIRED -> grades.filter { gradeNature(it) == "required" }
        GradeNatureFilter.ELECTIVE -> grades.filter { gradeNature(it) == "elective" }
    }

    fun sortableScoreValue(grade: GradeRecord): Double? {
        gradeNumber(grade.score)?.let { return it }
        return when (cleanGradeText(grade.score)) {
            "优秀", "优" -> 95.0
            "良好", "良" -> 85.0
            "中等", "中" -> 75.0
            "及格", "合格", "通过" -> 65.0
            "不及格", "不合格", "未通过" -> 50.0
            "缺考", "作弊" -> 0.0
            else -> grade.gpa?.let { it * 10.0 + 50.0 }
        }
    }

    fun sortSemesterGrades(grades: List<GradeRecord>, order: GradeSortOrder): List<GradeRecord> = when (order) {
        GradeSortOrder.DEFAULT -> grades
        GradeSortOrder.SCORE_DESC -> grades.sortedWith(
            compareByDescending<GradeRecord> { sortableScoreValue(it) ?: -1.0 }
                .thenByDescending { it.gpa ?: -1.0 }
        )
        GradeSortOrder.SCORE_ASC -> grades.sortedWith(
            compareBy<GradeRecord> { sortableScoreValue(it) ?: Double.MAX_VALUE }
                .thenBy { it.gpa ?: Double.MAX_VALUE }
        )
    }

    fun groupGradesBySemester(grades: List<GradeRecord>): List<SemesterGradeGroup> {
        val grouped = LinkedHashMap<String, MutableList<GradeRecord>>()
        for (g in grades) {
            val key = g.termCode.ifEmpty { g.termName }.ifEmpty { "未标注学期" }
            grouped.getOrPut(key) { mutableListOf() }.add(g)
        }
        return grouped.entries.map { (key, list) ->
            val first = list.first()
            val gpaSummary = calculateWeightedGpa(list)
            SemesterGradeGroup(
                key = key,
                code = first.termCode,
                name = first.termName.ifEmpty { "学期未标注" },
                label = first.termLabel.ifEmpty { "学期" },
                sortKey = first.termSortKey,
                grades = list,
                gpa = gpaSummary.gpa,
                credits = gpaSummary.credits,
                includedCount = gpaSummary.includedCount,
                excludedCount = gpaSummary.excludedCount,
                courseCount = list.size,
                totalCredits = positiveCreditTotal(list),
            )
        }.sortedWith { left, right ->
            if (left.sortKey != right.sortKey) right.sortKey.compareTo(left.sortKey)
            else ZH_COLLATOR.compare(right.name, left.name)
        }
    }

    fun summarizeGradeData(grades: List<GradeRecord>): GradeSummary {
        val semesters = groupGradesBySemester(grades)
        val detailCount = grades.count { it.splits.isNotEmpty() }
        return GradeSummary(
            semesters = semesters,
            semesterCount = semesters.size,
            courseCount = grades.size,
            detailCount = detailCount,
            cumulative = calculateWeightedGpa(grades),
        )
    }

    data class ParsedGrades(val grades: List<GradeRecord>, val total: Int)

    fun parseGradeResponse(text: String): ParsedGrades {
        val trimmed = text.removePrefix("\uFEFF").trim()
        val rowsArray: JSONArray
        var rawTotal = -1
        when {
            trimmed.startsWith("[") -> {
                rowsArray = try { JSONArray(trimmed) } catch (_: Exception) {
                    throw IllegalArgumentException("成绩接口返回了无法识别的数据格式")
                }
            }
            trimmed.startsWith("{") -> {
                val obj = try { JSONObject(trimmed) } catch (_: Exception) {
                    throw IllegalArgumentException("成绩接口返回了无法识别的数据格式")
                }
                val dataObj = obj.optJSONObject("data")
                rowsArray = obj.optJSONArray("rows")
                    ?: dataObj?.optJSONArray("rows")
                    ?: obj.optJSONArray("data")
                    ?: run {
                        val msg = cleanGradeText(obj.opt("message") ?: obj.opt("msg"))
                        throw IllegalArgumentException(msg.ifEmpty { "成绩接口返回了无法识别的数据格式" })
                    }
                val totalVal = if (obj.has("total") && !obj.isNull("total")) obj.opt("total")
                else dataObj?.takeIf { it.has("total") && !it.isNull("total") }?.opt("total")
                rawTotal = gradeNumber(totalVal)?.toInt()?.takeIf { it >= 0 } ?: -1
            }
            else -> throw IllegalArgumentException("成绩接口返回了无法识别的数据格式")
        }

        val records = buildList(rowsArray.length()) {
            for (i in 0 until rowsArray.length()) {
                rowsArray.optJSONObject(i)?.let { add(it) }
            }
        }
        val grades = normalizeGrades(records)
        val total = if (rawTotal >= 0) rawTotal else records.size
        return ParsedGrades(grades = grades, total = total)
    }

    fun formatGradeGpa(value: Double?): String =
        if (value != null && value.isFinite()) String.format(Locale.US, "%.3f", value) else "—"

    fun formatGradeCredit(value: Double?): String {
        if (value == null || !value.isFinite()) return "—"
        val rounded = round(value * 100.0) / 100.0
        return if (abs(rounded - round(rounded)) < 1e-9) {
            round(rounded).toLong().toString()
        } else {
            rounded.toString()
        }
    }
}
