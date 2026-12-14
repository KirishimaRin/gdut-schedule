package edu.gdut.schedule.domain

import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.text.Collator
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object ScheduleDomain {
    val DAY_NAMES = arrayOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")

    val PERIOD_TIMES: List<PeriodTime> = listOf(
        PeriodTime(1, "08:30", "09:15"),
        PeriodTime(2, "09:20", "10:05"),
        PeriodTime(3, "10:25", "11:10"),
        PeriodTime(4, "11:15", "12:00"),
        PeriodTime(5, "13:50", "14:35"),
        PeriodTime(6, "14:40", "15:25"),
        PeriodTime(7, "15:30", "16:15"),
        PeriodTime(8, "16:30", "17:15"),
        PeriodTime(9, "17:20", "18:05"),
        PeriodTime(10, "18:30", "19:15"),
        PeriodTime(11, "19:20", "20:05"),
        PeriodTime(12, "20:10", "20:55"),
    )

    private val PERIOD_MAP = PERIOD_TIMES.associateBy { it.period }
    private val ZH_COLLATOR: Collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)
    private val DATE_KEY_REGEX = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")
    private val SEMESTER_REGEX = Regex("""^(\d{4})(\d{2})$""")
    private val PERIOD_RANGE_REGEX = Regex("""(?:^|[^0-9])(\d{1,2})\s*-\s*(\d{1,2})(?=[^0-9]|$)""")
    private val NON_DIGIT_REGEX = Regex("""[^0-9]+""")
    private val CLOCK_REGEX = Regex("""^(\d{1,2}):(\d{2})$""")
    private val ICS_UTC_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm'00Z'", Locale.US)

    /** Dynamic semester code calculation (never frozen at app start). */
    fun detectDefaultSemester(today: LocalDate = LocalDate.now()): String {
        val year = today.year
        val month = today.monthValue
        return when {
            month >= 8 -> "${year}01"
            month == 1 -> "${year - 1}01"
            else -> "${year - 1}02"
        }
    }

    fun semesterDisplayLabel(semester: String): String {
        val m = SEMESTER_REGEX.matchEntire(semester.trim()) ?: return semester
        val year = m.groupValues[1].toInt()
        return when (m.groupValues[2]) {
            "01" -> "$year 秋季学期"
            "02" -> "${year + 1} 春季学期"
            "03" -> "${year + 1} 夏季学期"
            else -> "$year-$semester 学期"
        }
    }

    fun fallbackSemesterStartMonday(semester: String): LocalDate {
        val m = SEMESTER_REGEX.matchEntire(semester.trim())
        val base = if (m != null) {
            val y = m.groupValues[1].toInt()
            if (m.groupValues[2] == "02") LocalDate.of(y + 1, 3, 1)
            else LocalDate.of(y, 9, 1)
        } else {
            LocalDate.of(2026, 8, 31)
        }
        return base.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }

    fun repairJson(text: String): String {
        val out = StringBuilder(text.length + 32)
        var inString = false
        var escaped = false
        for (i in text.indices) {
            val ch = text[i]
            if (!inString) {
                if (ch == '"') inString = true
                out.append(ch)
                continue
            }
            if (escaped) {
                escaped = false
                out.append(ch)
                continue
            }
            if (ch == '\\') {
                escaped = true
                out.append(ch)
                continue
            }
            if (ch == '"') {
                var nextIdx = i + 1
                while (nextIdx < text.length && text[nextIdx].isWhitespace()) nextIdx += 1
                val nextChar = if (nextIdx < text.length) text[nextIdx] else null
                if (nextChar == null || nextChar == ',' || nextChar == '}' || nextChar == ':' || nextChar == ']') {
                    inString = false
                    out.append(ch)
                } else {
                    out.append("\\\"")
                }
                continue
            }
            out.append(ch)
        }
        return out.toString()
    }

    /** Fast-path standard JSONArray parse; only falls back to repairJson on syntax error. */
    fun parseApiResponse(text: String): JSONArray {
        val cleaned = text.removePrefix("\uFEFF").trim()
        val payload = try {
            JSONArray(cleaned)
        } catch (_: Exception) {
            try {
                JSONArray(repairJson(cleaned))
            } catch (_: Exception) {
                throw IllegalArgumentException("课表接口返回了无法识别的数据格式")
            }
        }
        if (payload.length() == 0 || payload.optJSONArray(0) == null) {
            throw IllegalArgumentException("课表接口返回了无法识别的数据格式")
        }
        return payload
    }

    data class MergedSemesterPayload(
        val records: List<JSONObject>,
        val calendarRows: List<JSONObject>,
        val week: Int,
    )

    fun mergeSemesterWithWeek(fullText: String, weekText: String): MergedSemesterPayload {
        val fullPayload = parseApiResponse(fullText)
        val weekPayload = parseApiResponse(weekText)
        val fullArr = fullPayload.optJSONArray(0) ?: JSONArray()
        val weekCoursesArr = weekPayload.optJSONArray(0) ?: JSONArray()
        val calArr = weekPayload.optJSONArray(1) ?: JSONArray()

        val records = buildList(fullArr.length()) {
            for (i in 0 until fullArr.length()) fullArr.optJSONObject(i)?.let { add(it) }
        }
        val calendarRows = buildList(calArr.length()) {
            for (i in 0 until calArr.length()) calArr.optJSONObject(i)?.let { add(it) }
        }
        var detectedWeek = 0
        for (i in 0 until weekCoursesArr.length()) {
            val zc = weekCoursesArr.optJSONObject(i)?.optString("zc", "")?.trim()?.toIntOrNull() ?: 0
            if (zc > 0) {
                detectedWeek = zc
                break
            }
        }
        return MergedSemesterPayload(records, calendarRows, detectedWeek)
    }

    private fun addPeriod(target: MutableSet<Int>, value: Int?) {
        if (value != null && value in 1..12) target.add(value)
    }

    private fun addPeriodRange(target: MutableSet<Int>, start: Int?, end: Int?) {
        if (start == null || end == null || start <= 0 || end <= 0) return
        val from = min(start, end)
        val to = max(start, end)
        if (to - from > 24) return
        for (p in from..to) addPeriod(target, p)
    }

    private fun addCompactPeriods(target: MutableSet<Int>, token: String) {
        if (token.length <= 2) {
            addPeriod(target, token.toIntOrNull())
            return
        }
        if (token.length % 2 == 0) {
            val pairs = mutableListOf<Int>()
            var ok = true
            var i = 0
            while (i + 1 < token.length) {
                val p = token.substring(i, i + 2).toIntOrNull()
                if (p == null || p !in 1..12) {
                    ok = false
                    break
                }
                pairs.add(p)
                i += 2
            }
            if (ok && pairs.isNotEmpty()) {
                for (p in pairs) addPeriod(target, p)
                return
            }
        }
        if (token.all { it in '1'..'9' }) {
            for (ch in token) addPeriod(target, ch - '0')
            return
        }
        val parsed = mutableListOf<Int>()
        var cursor = 0
        while (cursor < token.length) {
            if (cursor + 1 < token.length) {
                val two = token.substring(cursor, cursor + 2).toIntOrNull()
                if (two != null && two in 10..12) {
                    parsed.add(two)
                    cursor += 2
                    continue
                }
            }
            val one = token[cursor] - '0'
            if (one in 1..9) {
                parsed.add(one)
                cursor += 1
                continue
            }
            return
        }
        for (p in parsed) addPeriod(target, p)
    }

    fun parsePeriods(vararg values: Any?): List<Int> {
        val periods = LinkedHashSet<Int>()
        for (value in values) {
            val raw = when (value) {
                null, JSONObject.NULL -> ""
                is List<*> -> value.joinToString(",")
                is JSONArray -> (0 until value.length()).mapNotNull { value.opt(it)?.toString() }.joinToString(",")
                else -> value.toString()
            }
            if (raw.isEmpty()) continue
            val normalized = buildString(raw.length) {
                for (ch in raw) {
                    when {
                        ch in '０'..'９' -> append((ch.code - 0xFEE0).toChar())
                        ch in charArrayOf('，', ',', '；', ';', '、') -> append(' ')
                        ch in charArrayOf('—', '–', '－', '~', '～', '至', '到') -> append('-')
                        else -> append(ch)
                    }
                }
            }
            var remaining = normalized
            for (m in PERIOD_RANGE_REGEX.findAll(normalized)) {
                addPeriodRange(periods, m.groupValues[1].toIntOrNull(), m.groupValues[2].toIntOrNull())
                remaining = remaining.replaceFirst(m.value, " ")
            }
            for (token in remaining.split(NON_DIGIT_REGEX)) {
                if (token.isNotEmpty()) addCompactPeriods(periods, token)
            }
        }
        return periods.sorted()
    }

    private fun crossesSessionBreak(leftEnd: Int, rightStart: Int): Boolean =
        (leftEnd == 4 && rightStart == 5) || (leftEnd == 9 && rightStart == 10)

    private fun periodsTouch(left: List<Int>, right: List<Int>): Boolean {
        if (left.isEmpty() || right.isEmpty()) return false
        val leftSet = left.toSet()
        if (right.any { it in leftSet }) return true
        val leftMin = left.min()
        val leftMax = left.max()
        val rightMin = right.min()
        val rightMax = right.max()
        if (leftMax + 1 == rightMin) return !crossesSessionBreak(leftMax, rightMin)
        if (rightMax + 1 == leftMin) return !crossesSessionBreak(rightMax, leftMin)
        return false
    }

    private fun mergeCourseContent(left: String, right: String): String =
        listOf(left.trim(), right.trim()).filter { it.isNotEmpty() }.distinct().joinToString("\n")

    /** O(N) grouped merging instead of O(N^2) linear scan. */
    private fun mergeCourseRecords(courses: List<CourseOccurrence>): List<CourseOccurrence> {
        val ordered = courses.sortedWith(
            compareBy<CourseOccurrence>({ it.week }, { it.weekday }, { it.startPeriod }, { it.endPeriod }, { it.id })
        )
        val noPeriods = mutableListOf<CourseOccurrence>()
        val buckets = LinkedHashMap<String, MutableList<CourseOccurrence>>()

        for (course in ordered) {
            if (course.periods.isEmpty()) {
                noPeriods.add(course)
                continue
            }
            val key = "${course.week}\u001F${course.weekday}\u001F${course.name}\u001F${course.teacher}\u001F${course.room}"
            val list = buckets.getOrPut(key) { mutableListOf() }
            val matchIdx = list.indexOfFirst { periodsTouch(it.periods, course.periods) }
            if (matchIdx < 0) {
                list.add(course)
            } else {
                val existing = list[matchIdx]
                val mergedPeriods = (existing.periods + course.periods).distinct().sorted()
                list[matchIdx] = existing.copy(
                    periods = mergedPeriods,
                    startPeriod = mergedPeriods.first(),
                    endPeriod = mergedPeriods.last(),
                    content = mergeCourseContent(existing.content, course.content),
                )
            }
        }
        val merged = noPeriods + buckets.values.flatten()
        return merged.sortedWith { l, r ->
            var c = l.week.compareTo(r.week)
            if (c != 0) return@sortedWith c
            c = l.weekday.compareTo(r.weekday)
            if (c != 0) return@sortedWith c
            c = l.startPeriod.compareTo(r.startPeriod)
            if (c != 0) return@sortedWith c
            ZH_COLLATOR.compare(l.name, r.name)
        }
    }

    fun normalizeCourses(records: List<JSONObject>): List<CourseOccurrence> {
        val normalized = records.map { r ->
            val periods = parsePeriods(r.opt("jcdm2"), r.opt("jcdm"))
            val week = r.optString("zc", "").trim().toIntOrNull() ?: 0
            val weekday = r.optString("xq", "").trim().toIntOrNull() ?: 0
            val name = r.optString("kcmc", "").trim().ifEmpty { "未命名课程" }
            val id = r.optString("dgksdm", "").trim()
                .ifEmpty { "$week-$weekday-${periods.joinToString(",")}-$name" }
            CourseOccurrence(
                id = id,
                name = name,
                teacher = r.optString("teaxms", "").trim(),
                weekday = weekday,
                periods = periods,
                startPeriod = periods.firstOrNull() ?: 0,
                endPeriod = periods.lastOrNull() ?: 0,
                week = week,
                room = r.optString("jxcdmc", "").trim(),
                classes = r.optString("jxbmc", "").trim(),
                teachingType = r.optString("jxhjmc", "").trim(),
                content = r.optString("sknrjj", "").trim(),
                source = "school",
            )
        }
        return mergeCourseRecords(normalized)
    }

    fun coursesForWeek(courses: List<CourseOccurrence>, week: Int): List<CourseOccurrence> =
        courses.filter { it.week == week }
            .sortedWith(compareBy<CourseOccurrence>({ it.weekday }, { it.startPeriod }))

    fun getWeekAnchor(calendarRows: List<JSONObject>): LocalDate? {
        for (row in calendarRows) {
            val weekday = row.optString("xqmc", "").trim().toIntOrNull() ?: continue
            if (weekday !in 1..7) continue
            val date = parseDateKey(row.optString("rq", "")) ?: continue
            return date.minusDays((weekday - 1).toLong())
        }
        return null
    }

    fun detectCurrentWeek(
        courses: List<CourseOccurrence>,
        today: LocalDate = LocalDate.now(),
        anchor: WeekAnchor? = null,
    ): Int? {
        val availableWeeks = courses.map { it.week }.filter { it > 0 }.distinct().sorted()
        if (availableWeeks.isEmpty()) return null

        val calculated = if (anchor != null && anchor.week > 0) {
            val diffDays = ChronoUnit.DAYS.between(anchor.monday, today)
            anchor.week + floor(diffDays / 7.0).toInt()
        } else {
            val fallbackMonday = fallbackAcademicStartMonday(today)
            val diffDays = ChronoUnit.DAYS.between(fallbackMonday, today)
            max(1, floor(diffDays / 7.0).toInt() + 1)
        }
        if (calculated in availableWeeks) return calculated
        return availableWeeks.minBy { abs(it - calculated) }
    }

    private fun fallbackAcademicStartMonday(today: LocalDate): LocalDate {
        val ref = when {
            today.monthValue >= 8 -> LocalDate.of(today.year, 9, 1)
            today.monthValue == 1 -> LocalDate.of(today.year - 1, 9, 1)
            else -> LocalDate.of(today.year, 3, 1)
        }
        return ref.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }

    fun getFirstWeekMonday(today: LocalDate = LocalDate.now()): LocalDate =
        today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun formatCourseTime(course: CourseOccurrence): String {
        val day = DAY_NAMES.getOrElse(course.weekday) { "" }
        if (course.periods.isEmpty()) return day
        return "$day 第${course.startPeriod}-${course.endPeriod}节"
    }

    fun clockForPeriod(period: Int, isStart: Boolean): String =
        PERIOD_MAP[period]?.let { if (isStart) it.start else it.end }.orEmpty()

    fun localDateKey(date: LocalDate): String =
        "${date.year}-${date.monthValue.toString().padStart(2, '0')}-${date.dayOfMonth.toString().padStart(2, '0')}"

    fun parseDateKey(value: String?): LocalDate? {
        val m = DATE_KEY_REGEX.matchEntire(value.orEmpty().trim()) ?: return null
        return try {
            LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        } catch (_: Exception) {
            null
        }
    }

    fun dateForWeekday(anchor: WeekAnchor?, week: Int, weekday: Int): LocalDate? {
        if (anchor == null || anchor.week <= 0 || week <= 0 || weekday !in 1..7) return null
        val anchorMon = anchor.monday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return anchorMon.plusDays((week - anchor.week) * 7L + (weekday - 1).toLong())
    }

    fun academicWeekForDate(date: LocalDate, anchor: WeekAnchor?): Int? {
        if (anchor == null || anchor.week <= 0) return null
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val anchorMon = anchor.monday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val diffDays = ChronoUnit.DAYS.between(anchorMon, monday)
        return anchor.week + floor(diffDays / 7.0).toInt()
    }

    fun schoolOccurrenceKey(course: CourseOccurrence): String {
        val datePart = course.dateKey.ifEmpty { "${course.week}-${course.weekday}" }
        val periodPart = if (course.periods.isNotEmpty()) course.periods.joinToString("-")
        else "${course.startPeriod}-${course.endPeriod}"
        return "school:${course.id.ifEmpty { course.name.ifEmpty { "course" } }}:$datePart:$periodPart"
    }

    fun materializeSchoolCourses(
        courses: List<CourseOccurrence>,
        anchor: WeekAnchor?,
    ): List<CourseOccurrence> =
        courses.filter { it.week > 0 && it.weekday in 1..7 }.map { course ->
            val date = dateForWeekday(anchor, course.week, course.weekday)
            val dateKey = date?.let { localDateKey(it) } ?: course.dateKey
            val copy = course.copy(source = "school", dateKey = dateKey)
            copy.copy(schoolOccurrenceKey = schoolOccurrenceKey(copy))
        }

    private fun customRuleDateRange(rule: CustomCourseRule): List<LocalDate> {
        val start = parseDateKey(rule.startDate) ?: return emptyList()
        val end = if (rule.repeat) parseDateKey(rule.endDate) else start
        if (end == null || end.isBefore(start)) return emptyList()
        val dates = mutableListOf<LocalDate>()
        var cursor = start
        val step = if (rule.repeat) 7L else 1L
        while (!cursor.isAfter(end) && dates.size <= 60) {
            dates.add(cursor)
            cursor = cursor.plusDays(step)
        }
        return dates
    }

    fun expandCustomCourseRule(rule: CustomCourseRule, anchor: WeekAnchor?): List<CourseOccurrence> {
        if (rule.id.isBlank() || rule.name.isBlank() || rule.startPeriod <= 0) return emptyList()
        val excluded = rule.excludedDates.toSet()
        val startP = rule.startPeriod
        val endP = max(startP, rule.endPeriod)
        val periods = (startP..endP).toList()

        return customRuleDateRange(rule)
            .filter { localDateKey(it) !in excluded }
            .mapNotNull { date ->
                val week = academicWeekForDate(date, anchor) ?: 0
                if (week <= 0) return@mapNotNull null
                val dateKey = localDateKey(date)
                val weekday = date.dayOfWeek.value // Monday=1 .. Sunday=7
                CourseOccurrence(
                    id = "custom:${rule.id}:$dateKey",
                    name = rule.name.trim(),
                    teacher = rule.teacher.trim(),
                    weekday = weekday,
                    periods = periods,
                    startPeriod = startP,
                    endPeriod = endP,
                    week = week,
                    room = rule.room.trim(),
                    teachingType = "自定义课程",
                    content = rule.note.trim(),
                    source = "custom",
                    dateKey = dateKey,
                    customRuleId = rule.id,
                    recurring = rule.repeat,
                    recurrenceStart = rule.startDate,
                    recurrenceEnd = rule.endDate.ifBlank { rule.startDate },
                )
            }
    }

    fun buildVisibleCourseOccurrences(
        schoolCourses: List<CourseOccurrence>,
        customRules: List<CustomCourseRule>,
        hiddenSchoolKeys: Set<String> = emptySet(),
        anchor: WeekAnchor? = null,
    ): List<CourseOccurrence> {
        val school = materializeSchoolCourses(schoolCourses, anchor)
            .filter { it.schoolOccurrenceKey !in hiddenSchoolKeys }
        val custom = customRules.flatMap { expandCustomCourseRule(it, anchor) }
        return (school + custom).sortedWith { l, r ->
            var c = l.dateKey.compareTo(r.dateKey)
            if (c != 0) return@sortedWith c
            c = l.startPeriod.compareTo(r.startPeriod)
            if (c != 0) return@sortedWith c
            ZH_COLLATOR.compare(l.name, r.name)
        }
    }

    fun findCustomCourseConflicts(
        rule: CustomCourseRule,
        schoolCourses: List<CourseOccurrence>,
        customRules: List<CustomCourseRule>,
        anchor: WeekAnchor?,
        hiddenSchoolKeys: Set<String> = emptySet(),
    ): List<CourseConflict> {
        val candidate = expandCustomCourseRule(rule, anchor)
        val school = materializeSchoolCourses(schoolCourses, anchor)
            .filter { it.schoolOccurrenceKey !in hiddenSchoolKeys }
        val existingCustom = customRules.filter { it.id != rule.id }
            .flatMap { expandCustomCourseRule(it, anchor) }
        val existingAll = school + existingCustom

        val conflicts = mutableListOf<CourseConflict>()
        for (occ in candidate) {
            val occSet = occ.periods.toSet()
            for (existing in existingAll) {
                if (existing.dateKey != occ.dateKey) continue
                val overlap = existing.periods.filter { it in occSet }.sorted()
                if (overlap.isEmpty()) continue
                conflicts.add(
                    CourseConflict(
                        source = existing.source,
                        course = existing.name,
                        dateKey = occ.dateKey,
                        startPeriod = overlap.first(),
                        endPeriod = overlap.last(),
                    )
                )
            }
        }
        return conflicts.sortedWith { l, r ->
            var c = l.dateKey.compareTo(r.dateKey)
            if (c != 0) return@sortedWith c
            c = l.startPeriod.compareTo(r.startPeriod)
            if (c != 0) return@sortedWith c
            ZH_COLLATOR.compare(l.course, r.course)
        }
    }

    fun describeCourseConflict(conflict: CourseConflict): String {
        val period = if (conflict.startPeriod == conflict.endPeriod) {
            "第${conflict.startPeriod}节"
        } else {
            "第${conflict.startPeriod}-${conflict.endPeriod}节"
        }
        val source = if (conflict.source == "custom") "自定义课程" else "学校课程"
        return "${conflict.dateKey} $period 与${source}《${conflict.course}》冲突"
    }

    fun buildCourseEvents(
        courses: List<CourseOccurrence>,
        anchor: WeekAnchor?,
        nowMs: Long = System.currentTimeMillis(),
        leadMinutes: Int = 30,
        afterStartMinutes: Int = 5,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<FocusEvent> {
        val safeLead = min(60, max(0, leadMinutes))
        val safeAfter = min(15, max(0, afterStartMinutes))

        data class Group(val startAt: Long, val endAt: Long, val expireAt: Long, val courses: MutableList<FocusCourseItem>)
        val groups = LinkedHashMap<Long, Group>()

        for (course in courses) {
            if (course.week <= 0 || course.weekday !in 1..7) continue
            val startClock = clockForPeriod(course.startPeriod, true)
            if (startClock.isEmpty()) continue
            val endClock = clockForPeriod(course.endPeriod, false).ifEmpty { startClock }
            val date = parseDateKey(course.dateKey) ?: dateForWeekday(anchor, course.week, course.weekday) ?: continue
            val (h, m) = startClock.split(":").map { it.toInt() }
            val startAt = date.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
            val endAt = startAt + safeAfter * 60_000L
            val expireAt = if (safeLead == 0 && safeAfter == 0) startAt + 60_000L else endAt
            if (expireAt <= nowMs) continue

            val g = groups.getOrPut(startAt) { Group(startAt, endAt, expireAt, mutableListOf()) }
            g.courses.add(
                FocusCourseItem(
                    name = course.name,
                    teacher = course.teacher,
                    room = course.room,
                    startPeriod = course.startPeriod,
                    endPeriod = course.endPeriod,
                    startTime = startClock,
                    endTime = endClock,
                    source = course.source.ifEmpty { "school" },
                    dateKey = course.dateKey,
                )
            )
        }

        return groups.values.sortedBy { it.startAt }.map { g ->
            val names = g.courses.map { it.name }.filter { it.isNotEmpty() }.distinct()
            val rooms = g.courses.map { it.room }.filter { it.isNotEmpty() }.distinct()
            val ranges = g.courses.map { "${it.startTime}-${it.endTime}" }.distinct()
            val timeLabel = ranges.joinToString(" / ")
            val room = rooms.joinToString(" / ")
            val name = names.joinToString("、")
            val content = listOf(timeLabel, room, name).filter { it.isNotEmpty() }.joinToString(" · ")
            val first = g.courses.first()
            val periodLabel = if (first.startPeriod == first.endPeriod) {
                "第${first.startPeriod}节"
            } else {
                "第${first.startPeriod}-${first.endPeriod}节"
            }
            val src = when {
                g.courses.all { it.source == "custom" } -> "custom"
                g.courses.any { it.source == "custom" } -> "mixed"
                else -> "school"
            }
            val dateKey = localDateKey(Instant.ofEpochMilli(g.startAt).atZone(zone).toLocalDate())
            FocusEvent(
                id = "focus-${g.startAt}",
                kind = "course",
                title = "即将上课",
                content = content,
                timeLabel = timeLabel,
                room = room,
                course = name,
                periodLabel = periodLabel,
                startAt = g.startAt,
                endAt = g.endAt,
                expireAt = g.expireAt,
                anchorTitle = "$name · $timeLabel",
                notifyAt = g.startAt - safeLead * 60_000L,
                courses = g.courses,
                dateKey = dateKey,
                source = src,
            )
        }
    }

    fun buildDailyCourseReminderEvents(
        courses: List<CourseOccurrence>,
        anchor: WeekAnchor?,
        nowMs: Long = System.currentTimeMillis(),
        days: Int = 30,
        reminderTime: String = "18:00",
        displayMinutes: Int = 10,
        upcomingSummaryForDate: ((Long) -> String)? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<FocusEvent> {
        val safeDisplay = min(30, max(1, displayMinutes))
        val m = CLOCK_REGEX.matchEntire(reminderTime.trim())
        val clockH = m?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..23 } ?: 18
        val clockM = m?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0

        val grouped = HashMap<String, MutableList<CourseOccurrence>>()
        for (c in courses) {
            val dk = c.dateKey.ifEmpty {
                dateForWeekday(anchor, c.week, c.weekday)?.let { localDateKey(it) }.orEmpty()
            }
            if (dk.isEmpty()) continue
            grouped.getOrPut(dk) { mutableListOf() }.add(c)
        }
        if (grouped.isEmpty()) return emptyList()

        fun periodRangeLabel(c: CourseOccurrence): String {
            val s = max(1, c.startPeriod)
            val e = max(s, c.endPeriod)
            return if (s == e) "${s}节" else "${s}-${e}节"
        }

        data class DaySummary(val rows: List<CourseOccurrence>, val lines: List<String>, val firstPeriod: String, val firstStart: String)
        fun summarizeDay(date: LocalDate): DaySummary {
            val rows = grouped[localDateKey(date)].orEmpty().sortedBy { it.startPeriod }
            fun bucket(label: String, list: List<CourseOccurrence>) =
                list.map { "$label ${periodRangeLabel(it)} · ${it.name}" }.distinct()
            val lines = bucket("上午", rows.filter { it.startPeriod <= 4 }) +
                bucket("下午", rows.filter { it.startPeriod in 5..9 }) +
                bucket("晚上", rows.filter { it.startPeriod >= 10 })
            val first = rows.firstOrNull()
            val firstPeriod = first?.let { periodRangeLabel(it) }.orEmpty()
            val firstStart = first?.let { PERIOD_MAP[it.startPeriod.coerceIn(1, 12)]?.start }.orEmpty()
            return DaySummary(rows, lines, firstPeriod, firstStart)
        }

        fun upcomingSuffix(atMs: Long): String {
            val t = upcomingSummaryForDate?.invoke(atMs)?.trim().orEmpty()
            return if (t.isNotEmpty()) "📌 $t" else ""
        }

        val nowZdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        var firstDate = nowZdt.toLocalDate()
        val todayTriggerMs = firstDate.atTime(clockH, clockM).atZone(zone).toInstant().toEpochMilli()
        if (todayTriggerMs <= nowMs) firstDate = firstDate.plusDays(1)

        val events = mutableListOf<FocusEvent>()
        val count = min(90, max(1, days))
        for (i in 0 until count) {
            val reminderDate = firstDate.plusDays(i.toLong())
            val notifyAt = reminderDate.atTime(clockH, clockM).atZone(zone).toInstant().toEpochMilli()
            val targetDate = reminderDate.plusDays(1)

            if (reminderDate.dayOfWeek == DayOfWeek.FRIDAY) {
                val sat = targetDate
                val sun = targetDate.plusDays(1)
                val satSum = summarizeDay(sat)
                val sunSum = summarizeDay(sun)
                if (satSum.rows.isEmpty() && sunSum.rows.isEmpty()) continue
                val total = satSum.lines.size + sunSum.lines.size
                val firstPeriod = if (satSum.rows.isNotEmpty()) satSum.firstPeriod else sunSum.firstPeriod
                val firstStart = if (satSum.rows.isNotEmpty()) satSum.firstStart else sunSum.firstStart
                val content = listOf(
                    if (satSum.rows.isNotEmpty()) "周六\n${satSum.lines.joinToString("\n")}" else "",
                    if (sunSum.rows.isNotEmpty()) "周日\n${sunSum.lines.joinToString("\n")}" else "",
                    upcomingSuffix(notifyAt),
                ).filter { it.isNotEmpty() }.joinToString("\n\n")
                events.add(
                    FocusEvent(
                        id = "course-weekend-${localDateKey(sat)}",
                        kind = "course-day",
                        title = "周末共 $total 门课程",
                        startAt = notifyAt,
                        endAt = notifyAt + safeDisplay * 60_000L,
                        notifyAt = notifyAt,
                        expireAt = notifyAt + safeDisplay * 60_000L,
                        chipLeft = "周末 $total 门课",
                        chipRight = if (firstPeriod.isNotEmpty()) "首节 $firstPeriod" else "周末有课程安排",
                        chipBadge = firstStart,
                        content = content,
                        courseNames = (satSum.rows + sunSum.rows).map { it.name }.filter { it.isNotEmpty() }.distinct(),
                        targetDate = "${localDateKey(sat)}/${localDateKey(sun)}",
                    )
                )
                continue
            }
            if (reminderDate.dayOfWeek == DayOfWeek.SATURDAY) continue

            val sum = summarizeDay(targetDate)
            val hasCourses = sum.rows.isNotEmpty()
            val dayCount = sum.lines.size
            val content = listOf(
                if (hasCourses) sum.lines.joinToString("\n") else "明日无课程",
                upcomingSuffix(notifyAt),
            ).filter { it.isNotEmpty() }.joinToString("\n\n")
            events.add(
                FocusEvent(
                    id = "course-day-${localDateKey(targetDate)}",
                    kind = "course-day",
                    title = if (hasCourses) "明日共 $dayCount 门课程" else "明日无课程",
                    startAt = notifyAt,
                    endAt = notifyAt + safeDisplay * 60_000L,
                    notifyAt = notifyAt,
                    expireAt = notifyAt + safeDisplay * 60_000L,
                    chipLeft = if (hasCourses) "明日 $dayCount 门课" else "明日无课程",
                    chipRight = if (hasCourses) {
                        if (sum.firstPeriod.isNotEmpty()) "首节 ${sum.firstPeriod}" else "明天有课程安排"
                    } else "",
                    chipBadge = if (hasCourses) sum.firstStart else "",
                    content = content,
                    courseNames = sum.rows.map { it.name }.filter { it.isNotEmpty() }.distinct(),
                    targetDate = localDateKey(targetDate),
                )
            )
        }
        return events
    }

    private data class TimeWindow(val startMs: Long, val endMs: Long, val startClock: String, val endClock: String)

    private fun resolveCourseWindow(course: CourseOccurrence, baseMonday: LocalDate, zone: ZoneId): TimeWindow? {
        if (course.week <= 0 || course.weekday !in 1..7 || course.startPeriod <= 0) return null
        val startClock = clockForPeriod(course.startPeriod, true)
        val endClock = clockForPeriod(if (course.endPeriod > 0) course.endPeriod else course.startPeriod, false)
        if (startClock.isEmpty() || endClock.isEmpty()) return null
        val date = parseDateKey(course.dateKey)
            ?: baseMonday.plusDays((course.week - 1) * 7L + (course.weekday - 1).toLong())
        val (sh, sm) = startClock.split(":").map { it.toInt() }
        val (eh, em) = endClock.split(":").map { it.toInt() }
        val startMs = date.atTime(sh, sm).atZone(zone).toInstant().toEpochMilli()
        val endMs = date.atTime(eh, em).atZone(zone).toInstant().toEpochMilli()
        if (endMs <= startMs) return null
        return TimeWindow(startMs, endMs, startClock, endClock)
    }

    private fun resolveExamWindow(exam: ExamRecord, zone: ZoneId): Pair<Long, Long>? {
        var startAt = exam.startAt ?: 0L
        var endAt = exam.endAt ?: 0L
        if (startAt <= 0L) {
            val d = parseDateKey(exam.date) ?: return null
            val clock = ExamDomain.clockParts(exam.time) ?: return null
            startAt = d.atTime(clock.startHour, clock.startMinute).atZone(zone).toInstant().toEpochMilli()
            if (clock.end != clock.start) {
                endAt = d.atTime(clock.endHour, clock.endMinute).atZone(zone).toInstant().toEpochMilli()
            }
        }
        if (startAt <= 0L) return null
        if (endAt <= startAt) endAt = startAt + 120 * 60_000L
        return startAt to endAt
    }

    private fun buildTaskCalendarReminderMinutes(
        task: TaskRecord,
        startAt: Long,
        dueAt: Long,
        nowMs: Long,
        zone: ZoneId,
    ): List<Int> {
        val rawMilestones = task.milestones
        if (rawMilestones.isEmpty() || dueAt <= nowMs) return emptyList()
        val dayMap = mapOf("7d" to 7L, "3d" to 3L, "1d" to 1L, "0d" to 0L)
        val dueDate = Instant.ofEpochMilli(dueAt).atZone(zone).toLocalDate()
        val mins = LinkedHashSet<Int>()

        val sprintAt = dueAt - 120 * 60_000L
        if (sprintAt > nowMs) {
            mins.add(max(0, ((startAt - sprintAt + 30_000L) / 60_000L).toInt()))
        }
        for (key in rawMilestones) {
            val daysBefore = dayMap[key] ?: continue
            val morning = dueDate.minusDays(daysBefore).atTime(9, 0)
                .atZone(zone).toInstant().toEpochMilli()
            if (morning <= nowMs) continue
            if (morning >= startAt - 60 * 60_000L) continue
            val diffMin = ((startAt - morning + 30_000L) / 60_000L).toInt()
            if (diffMin in 0..(14 * 24 * 60)) mins.add(diffMin)
        }
        if (mins.isEmpty()) mins.add(0)
        return mins.sorted()
    }

    fun buildCalendarSyncEvents(
        courses: List<CourseOccurrence> = emptyList(),
        exams: List<ExamRecord> = emptyList(),
        tasks: List<TaskRecord> = emptyList(),
        firstWeekMonday: LocalDate = getFirstWeekMonday(),
        includeCourses: Boolean = true,
        includeExams: Boolean = true,
        includeTasks: Boolean = true,
        courseLeadMinutes: Int = 30,
        examLeadMinutes: Int = 30,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<CalendarSyncEvent> {
        val safeCourseLead = min(1440, max(0, courseLeadMinutes))
        val safeExamLead = min(1440, max(0, examLeadMinutes))
        val events = mutableListOf<CalendarSyncEvent>()

        if (includeCourses) {
            for (course in courses) {
                val win = resolveCourseWindow(course, firstWeekMonday, zone) ?: continue
                if (win.endMs <= nowMs) continue
                val location = course.room.ifEmpty {
                    course.content.split(Regex("""[，,。\r\n]""")).firstOrNull()?.trim().orEmpty()
                }
                val desc = listOf(
                    "第${course.week}周 · ${win.startClock}-${win.endClock}",
                    if (course.teacher.isNotEmpty()) "教师：${course.teacher}" else "",
                    if (course.classes.isNotEmpty()) "教学班：${course.classes}" else "",
                    "由「广工课表」同步",
                ).filter { it.isNotEmpty() }.joinToString("\n")
                events.add(
                    CalendarSyncEvent(
                        kind = "course",
                        title = course.name.trim().ifEmpty { "课程" },
                        location = location,
                        description = desc,
                        startAt = win.startMs,
                        endAt = win.endMs,
                        reminderMinutes = safeCourseLead,
                    )
                )
            }
        }

        if (includeExams) {
            for (exam in exams) {
                val (startMs, endMs) = resolveExamWindow(exam, zone) ?: continue
                if (endMs <= nowMs) continue
                val titleName = exam.course.trim().ifEmpty { "考试" }
                val desc = listOf(
                    if (exam.time.isNotEmpty()) "时间：${exam.date} ${exam.time}".trim() else "",
                    if (exam.location.isNotEmpty()) "考场：${exam.location}" else "",
                    if (exam.campus.isNotEmpty()) "校区：${exam.campus}" else "",
                    if (exam.form.isNotEmpty()) "形式：${exam.form}" else "",
                    if (exam.teachers.isNotEmpty()) "监考：${exam.teachers}" else "",
                    "由「广工课表」同步",
                ).filter { it.isNotEmpty() }.joinToString("\n")
                events.add(
                    CalendarSyncEvent(
                        kind = "exam",
                        title = "考试 · $titleName",
                        location = exam.location.trim(),
                        description = desc,
                        startAt = startMs,
                        endAt = endMs,
                        reminderMinutes = safeExamLead,
                    )
                )
            }
        }

        if (includeTasks) {
            for (task in tasks) {
                if (task.done || task.dueAt <= nowMs) continue
                val startAt = task.dueAt - 30 * 60_000L
                val titleName = task.title.trim().ifEmpty { "待办 DDL" }
                val desc = listOf(
                    "截止时间：${task.dueDate} ${task.dueTime}".trim(),
                    if (task.course.isNotEmpty()) "关联课程：${task.course}" else "",
                    if (task.note.isNotEmpty()) "备注：${task.note}" else "",
                    "由「广工课表」同步",
                ).filter { it.isNotEmpty() }.joinToString("\n")
                events.add(
                    CalendarSyncEvent(
                        kind = "task",
                        taskId = task.id,
                        title = "DDL · $titleName",
                        location = task.course.trim(),
                        description = desc,
                        startAt = startAt,
                        endAt = task.dueAt,
                        reminderMinutesList = buildTaskCalendarReminderMinutes(task, startAt, task.dueAt, nowMs, zone),
                    )
                )
            }
        }

        return events.sortedWith(compareBy<CalendarSyncEvent>({ it.startAt }, { it.endAt }))
    }

    private fun escapeIcsText(value: String): String =
        value.replace("\\", "\\\\")
            .replace("\r\n", "\\n")
            .replace("\n", "\\n")
            .replace(";", "\\;")
            .replace(",", "\\,")

    fun foldIcsLine(line: String): String {
        if (line.toByteArray(StandardCharsets.UTF_8).size <= 75) return line
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        var currentBytes = 0
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val ch = String(Character.toChars(cp))
            val chBytes = ch.toByteArray(StandardCharsets.UTF_8).size
            if (currentBytes + chBytes > 75 && current.isNotEmpty()) {
                chunks.add(current.toString())
                current.clear()
                current.append(' ').append(ch)
                currentBytes = 1 + chBytes
            } else {
                current.append(ch)
                currentBytes += chBytes
            }
            i += Character.charCount(cp)
        }
        if (current.isNotEmpty()) chunks.add(current.toString())
        return chunks.joinToString("\r\n")
    }

    fun toIcs(
        courses: List<CourseOccurrence>,
        firstWeekMonday: LocalDate = getFirstWeekMonday(),
        exams: List<ExamRecord> = emptyList(),
        tasks: List<TaskRecord> = emptyList(),
        courseLeadMinutes: Int = 30,
        examLeadMinutes: Int = 30,
        includeAlarms: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        fun stamp(ms: Long): String = ICS_UTC_FMT.format(Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC))
        val safeCourseLead = min(1440, max(0, courseLeadMinutes))
        val safeExamLead = min(1440, max(0, examLeadMinutes))
        val dtStamp = stamp(nowMs)

        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//GDUT Schedule//ZH-CN",
            "CALSCALE:GREGORIAN",
            "METHOD:PUBLISH",
        )

        for (course in courses) {
            val win = resolveCourseWindow(course, firstWeekMonday, zone) ?: continue
            val title = if (course.teacher.isNotEmpty()) "${course.name} - ${course.teacher}" else course.name
            val location = course.room.ifEmpty {
                course.content.split(Regex("""[，,。\r\n]""")).firstOrNull()?.trim().orEmpty()
            }
            lines.addAll(
                listOf(
                    "BEGIN:VEVENT",
                    "UID:${course.id}-${course.week}-${course.weekday}-${course.startPeriod}-${course.endPeriod}@gdut-schedule",
                    "DTSTAMP:$dtStamp",
                    "DTSTART:${stamp(win.startMs)}",
                    "DTEND:${stamp(win.endMs)}",
                    "SUMMARY:${escapeIcsText(title)}",
                    "LOCATION:${escapeIcsText(location)}",
                    "DESCRIPTION:${escapeIcsText("第${course.week}周\n${course.classes}")}",
                )
            )
            if (includeAlarms) {
                lines.addAll(
                    listOf(
                        "BEGIN:VALARM",
                        "ACTION:DISPLAY",
                        "TRIGGER:-PT${safeCourseLead}M",
                        "DESCRIPTION:${escapeIcsText("${course.name.ifEmpty { "课程" }}即将开始")}",
                        "END:VALARM",
                    )
                )
            }
            lines.add("END:VEVENT")
        }

        for (exam in exams) {
            val (startMs, endMs) = resolveExamWindow(exam, zone) ?: continue
            val examTitle = "考试 · ${exam.course.ifEmpty { "未命名考试" }}"
            val examLoc = exam.location.trim()
            val examDesc = listOf(
                if (exam.time.isNotEmpty()) "时间：${exam.date} ${exam.time}".trim() else "",
                if (examLoc.isNotEmpty()) "考场：$examLoc" else "",
                if (exam.teachers.isNotEmpty()) "监考：${exam.teachers}" else "",
            ).filter { it.isNotEmpty() }.joinToString("\n")
            lines.addAll(
                listOf(
                    "BEGIN:VEVENT",
                    "UID:exam-${exam.id.ifEmpty { startMs.toString() }}@gdut-schedule",
                    "DTSTAMP:$dtStamp",
                    "DTSTART:${stamp(startMs)}",
                    "DTEND:${stamp(endMs)}",
                    "SUMMARY:${escapeIcsText(examTitle)}",
                    "LOCATION:${escapeIcsText(examLoc)}",
                    "DESCRIPTION:${escapeIcsText(examDesc)}",
                )
            )
            if (includeAlarms) {
                lines.addAll(
                    listOf(
                        "BEGIN:VALARM",
                        "ACTION:DISPLAY",
                        "TRIGGER:-PT${safeExamLead}M",
                        "DESCRIPTION:${escapeIcsText("${examTitle}即将开始")}",
                        "END:VALARM",
                    )
                )
            }
            lines.add("END:VEVENT")
        }

        for (task in tasks) {
            if (task.done) continue
            val startAt = task.dueAt - 30 * 60_000L
            val taskTitle = "DDL · ${task.title.ifEmpty { "待办任务" }}"
            val taskLoc = task.course.trim()
            val taskDesc = listOf(
                "截止时间：${task.dueDate} ${task.dueTime}".trim(),
                if (taskLoc.isNotEmpty()) "关联课程：$taskLoc" else "",
                if (task.note.isNotEmpty()) "备注：${task.note}" else "",
            ).filter { it.isNotEmpty() }.joinToString("\n")
            lines.addAll(
                listOf(
                    "BEGIN:VEVENT",
                    "UID:task-${task.id.ifEmpty { task.dueAt.toString() }}@gdut-schedule",
                    "DTSTAMP:$dtStamp",
                    "DTSTART:${stamp(startAt)}",
                    "DTEND:${stamp(task.dueAt)}",
                    "SUMMARY:${escapeIcsText(taskTitle)}",
                    "LOCATION:${escapeIcsText(taskLoc)}",
                    "DESCRIPTION:${escapeIcsText(taskDesc)}",
                )
            )
            if (includeAlarms) {
                val reminderList = buildTaskCalendarReminderMinutes(task, startAt, task.dueAt, nowMs, zone)
                for (mins in reminderList) {
                    lines.addAll(
                        listOf(
                            "BEGIN:VALARM",
                            "ACTION:DISPLAY",
                            "TRIGGER:-PT${mins}M",
                            "DESCRIPTION:${escapeIcsText("$taskTitle 即将截止")}",
                            "END:VALARM",
                        )
                    )
                }
            }
            lines.add("END:VEVENT")
        }

        lines.add("END:VCALENDAR")
        return lines.joinToString("\r\n") { foldIcsLine(it) }
    }
}
