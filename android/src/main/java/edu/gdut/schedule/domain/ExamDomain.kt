package edu.gdut.schedule.domain

import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ExamDomain {
    const val EXAM_REMINDER_AFTER_START_MINUTES = 5
    private const val EXAM_REMINDER_AFTER_START_MS = EXAM_REMINDER_AFTER_START_MINUTES * 60_000L

    private val WEEKDAY_LABELS = arrayOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")
    private val ZH_COLLATOR: Collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)

    private val FIELD_ID = listOf("id", "ksid", "examId")
    private val FIELD_COURSE = listOf("kcmc", "kcmc_mc", "courseName", "course")
    private val FIELD_DATE = listOf("ksrq", "ksrq_str", "examDate", "date")
    private val FIELD_TIME = listOf("kssj", "kssjms", "examTime", "time")
    private val FIELD_LOCATION = listOf("kscdmc", "kscd", "examRoom", "location")
    private val FIELD_TEACHERS = listOf("jkteaxms", "jkteaxm", "examTeachers", "teachers", "teacher")
    private val FIELD_CAMPUS = listOf("ksxqmc", "ksxq", "campusName", "campus")
    private val FIELD_FORM = listOf("ksxsmc", "ksxs", "ksfsmc", "ksfs", "examForm", "form")
    private val FIELD_WEEK = listOf("kszc", "ksz", "examWeek", "week")
    private val FIELD_WEEKDAY = listOf("xqmc", "xq", "examWeekday", "weekday")
    private val FIELD_PERIODS = listOf("ksjcdm", "zyjc", "ksjc", "jcdm", "periods")
    private val FIELD_PAPER_NO = listOf("sjbh", "kssjbh", "paperNo")
    private val FIELD_ARRANGEMENT = listOf("ksaplxmc", "aplxmc", "aplx", "arrangementType")
    private val FIELD_CATEGORY = listOf("kslbmc", "kslb", "category")
    private val FIELD_SOURCE = listOf("source", "examSource")

    private val DATE_SEP_REGEX = Regex("""(\d{4})\s*[-/.年]\s*(\d{1,2})\s*[-/.月]\s*(\d{1,2})""")
    private val DATE_COMPACT_REGEX = Regex("""^(\d{4})(\d{2})(\d{2})$""")
    private val CLOCK_COLON_REGEX = Regex("""(\d{1,2})\s*:\s*(\d{1,2})(?:\s*-+\s*(\d{1,2})\s*:\s*(\d{1,2}))?""")
    private val CLOCK_COMPACT_REGEX = Regex("""^(\d{2})(\d{2})(?:\s*-+\s*(\d{2})(\d{2}))?$""")
    private val PERIOD_NUM_REGEX = Regex("""\d{1,2}""")

    internal data class ClockInfo(
        val start: String,
        val end: String,
        val startHour: Int,
        val startMinute: Int,
        val endHour: Int,
        val endMinute: Int,
        val startMinutes: Int,
        val endMinutes: Int,
    )

    private fun cleanText(value: Any?): String {
        if (value == null || value === JSONObject.NULL) return ""
        if (value is JSONArray) {
            return buildList {
                for (i in 0 until value.length()) {
                    val t = cleanText(value.opt(i))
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

    private fun field(obj: JSONObject, lower: Map<String, Any?>, aliases: List<String>): String {
        for (alias in aliases) {
            val raw = if (obj.has(alias) && !obj.isNull(alias)) obj.opt(alias)
            else lower[alias.lowercase(Locale.ROOT)]
            val text = cleanText(raw)
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    private fun pad2(v: Int): String = v.toString().padStart(2, '0')

    fun parseExamDate(value: String?): String {
        val text = cleanText(value)
        if (text.isEmpty()) return ""
        val match = DATE_SEP_REGEX.find(text) ?: DATE_COMPACT_REGEX.find(text) ?: return ""
        val year = match.groupValues[1].toIntOrNull() ?: return ""
        val month = match.groupValues[2].toIntOrNull() ?: return ""
        val day = match.groupValues[3].toIntOrNull() ?: return ""
        return try {
            val d = LocalDate.of(year, month, day)
            "${d.year}-${pad2(d.monthValue)}-${pad2(d.dayOfMonth)}"
        } catch (_: Exception) {
            ""
        }
    }

    internal fun clockParts(value: String?): ClockInfo? {
        val raw = cleanText(value)
        if (raw.isEmpty()) return null
        val normalized = buildString(raw.length) {
            for (ch in raw) {
                when {
                    ch in '０'..'９' -> append((ch.code - 0xFEE0).toChar())
                    ch == '：' -> append(':')
                    ch in charArrayOf('—', '–', '－', '~', '～', '至', '到') -> append('-')
                    else -> append(ch)
                }
            }
        }.replace(Regex("-{3,}"), "--")

        val match = CLOCK_COLON_REGEX.find(normalized)
            ?: CLOCK_COMPACT_REGEX.find(normalized)
            ?: return null
        val sh = match.groupValues[1].toIntOrNull() ?: return null
        val sm = match.groupValues[2].toIntOrNull() ?: return null
        val eh = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: sh
        val em = match.groupValues[4].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: sm
        if (sh !in 0..23 || eh !in 0..23 || sm !in 0..59 || em !in 0..59) return null
        return ClockInfo(
            start = "${pad2(sh)}:${pad2(sm)}",
            end = "${pad2(eh)}:${pad2(em)}",
            startHour = sh,
            startMinute = sm,
            endHour = eh,
            endMinute = em,
            startMinutes = sh * 60 + sm,
            endMinutes = eh * 60 + em,
        )
    }

    fun normalizeExamTime(value: String?): String {
        val parsed = clockParts(value) ?: return ""
        return if (parsed.start == parsed.end) parsed.start else "${parsed.start}-${parsed.end}"
    }

    fun examPeriodRange(
        exam: ExamRecord,
        periodTimes: List<PeriodTime> = ScheduleDomain.PERIOD_TIMES,
    ): PeriodRange? {
        val parsed = clockParts(exam.time)
        if (parsed != null) {
            val startMin = parsed.startMinutes
            val endMin = if (parsed.endMinutes > parsed.startMinutes) parsed.endMinutes else parsed.startMinutes + 1
            val overlaps = periodTimes.filter { p ->
                val pStart = clockParts(p.start)?.startMinutes ?: return@filter false
                val pEnd = clockParts(p.end)?.endMinutes ?: return@filter false
                pStart < endMin && pEnd > startMin
            }.sortedBy { it.period }
            if (overlaps.isNotEmpty()) {
                return PeriodRange(overlaps.first().period, overlaps.last().period)
            }
        }
        val periodText = cleanText(exam.periods)
        if (periodText.isNotEmpty()) {
            val nums = PERIOD_NUM_REGEX.findAll(periodText)
                .mapNotNull { it.value.toIntOrNull() }
                .filter { it in 1..12 }
                .toList()
            if (nums.isNotEmpty()) {
                return PeriodRange(nums.min(), nums.max())
            }
        }
        return null
    }

    private fun weekdayLabel(raw: String): String {
        val text = cleanText(raw)
        if (text.isEmpty()) return ""
        val num = text.toIntOrNull()
        return if (num != null && num in 1..7) WEEKDAY_LABELS[num] else text
    }

    private fun normalizeExam(
        record: JSONObject,
        index: Int,
        forcedSource: String? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ExamRecord {
        val lower = lowerCaseMap(record)
        val date = parseExamDate(field(record, lower, FIELD_DATE))
        val localDate = date.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
        val timeInfo = clockParts(field(record, lower, FIELD_TIME))
        val time = if (timeInfo != null) {
            if (timeInfo.start == timeInfo.end) timeInfo.start else "${timeInfo.start}-${timeInfo.end}"
        } else ""

        var startAt: Long? = null
        var endAt: Long? = null
        if (localDate != null && timeInfo != null) {
            startAt = localDate.atTime(timeInfo.startHour, timeInfo.startMinute)
                .atZone(zone).toInstant().toEpochMilli()
            if (timeInfo.end != timeInfo.start) {
                val computedEnd = localDate.atTime(timeInfo.endHour, timeInfo.endMinute)
                    .atZone(zone).toInstant().toEpochMilli()
                endAt = max(startAt, computedEnd)
            }
        }

        val id = field(record, lower, FIELD_ID)
        val course = field(record, lower, FIELD_COURSE).ifEmpty { "未命名考试" }
        val source = forcedSource ?: if (field(record, lower, FIELD_SOURCE) == "custom") "custom" else "official"
        val createdAtRaw = record.optLong("createdAt", 0L).takeIf { it > 0L }

        return ExamRecord(
            id = id.ifEmpty { "exam-$index-$date-$time-$course" },
            course = course,
            date = date,
            dateLabel = if (localDate != null) {
                "${localDate.year}年${localDate.monthValue}月${localDate.dayOfMonth}日"
            } else "日期待定",
            time = time,
            startAt = startAt,
            endAt = endAt,
            location = field(record, lower, FIELD_LOCATION),
            teachers = field(record, lower, FIELD_TEACHERS),
            campus = field(record, lower, FIELD_CAMPUS),
            form = field(record, lower, FIELD_FORM),
            week = field(record, lower, FIELD_WEEK),
            weekday = weekdayLabel(field(record, lower, FIELD_WEEKDAY)),
            periods = field(record, lower, FIELD_PERIODS),
            paperNo = field(record, lower, FIELD_PAPER_NO),
            arrangementType = field(record, lower, FIELD_ARRANGEMENT),
            category = field(record, lower, FIELD_CATEGORY),
            source = source,
            createdAt = createdAtRaw,
        )
    }

    fun normalizeExamRecord(
        exam: ExamRecord,
        forcedSource: String? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): ExamRecord {
        val date = parseExamDate(exam.date)
        val localDate = date.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
        val timeInfo = clockParts(exam.time)
        val time = if (timeInfo != null) {
            if (timeInfo.start == timeInfo.end) timeInfo.start else "${timeInfo.start}-${timeInfo.end}"
        } else ""
        var startAt: Long? = null
        var endAt: Long? = null
        if (localDate != null && timeInfo != null) {
            startAt = localDate.atTime(timeInfo.startHour, timeInfo.startMinute)
                .atZone(zone).toInstant().toEpochMilli()
            if (timeInfo.end != timeInfo.start) {
                val computedEnd = localDate.atTime(timeInfo.endHour, timeInfo.endMinute)
                    .atZone(zone).toInstant().toEpochMilli()
                endAt = max(startAt, computedEnd)
            }
        }
        return exam.copy(
            course = cleanText(exam.course).ifEmpty { "未命名考试" },
            date = date,
            dateLabel = if (localDate != null) {
                "${localDate.year}年${localDate.monthValue}月${localDate.dayOfMonth}日"
            } else "日期待定",
            time = time,
            startAt = startAt,
            endAt = endAt,
            source = forcedSource ?: exam.source,
        )
    }

    fun examCountdown(
        exam: ExamRecord,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): ExamCountdown {
        val examDate = parseExamDate(exam.date).takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
            ?: return ExamCountdown(ended = false, days = null, label = "日期待定")
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(today, examDate).toInt()
        val ended = (exam.endAt != null && exam.endAt <= nowMs) || (exam.endAt == null && days < 0)
        return when {
            ended -> ExamCountdown(true, days, "已结束")
            days == 0 -> ExamCountdown(false, 0, "今天")
            days == 1 -> ExamCountdown(false, 1, "明天")
            days > 1 -> ExamCountdown(false, days, "还有 $days 天")
            else -> ExamCountdown(false, days, "即将开始")
        }
    }

    private fun examSortTime(exam: ExamRecord, zone: ZoneId): Long {
        exam.startAt?.let { return it }
        val d = parseExamDate(exam.date).takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
        return d?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE
    }

    fun sortExams(
        exams: List<ExamRecord>,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ExamRecord> {
        return exams.sortedWith { left, right ->
            val leftEnded = examCountdown(left, nowMs, zone).ended
            val rightEnded = examCountdown(right, nowMs, zone).ended
            if (leftEnded != rightEnded) return@sortedWith if (leftEnded) 1 else -1

            val lt = examSortTime(left, zone)
            val rt = examSortTime(right, zone)
            if (lt != rt) {
                return@sortedWith if (leftEnded) rt.compareTo(lt) else lt.compareTo(rt)
            }
            ZH_COLLATOR.compare(left.course, right.course)
        }
    }

    private fun examReminderDetail(exams: List<ExamRecord>): String =
        exams.joinToString("\n\n") { exam ->
            val time = listOf(exam.dateLabel, exam.time).filter { it.isNotEmpty() }.joinToString(" ")
            listOf(
                exam.course.ifEmpty { "考试提醒" },
                time.ifEmpty { "时间待定" },
                exam.location.ifEmpty { "地点待定" },
            ).joinToString(" · ")
        }

    fun buildExamReminderEvents(
        exams: List<ExamRecord>,
        nowMs: Long = System.currentTimeMillis(),
        leadMinutes: Int = 30,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<FocusEvent> {
        val safeLead = min(60, max(0, leadMinutes))
        val groups = LinkedHashMap<Long, MutableList<ExamRecord>>()
        val seenKeys = HashSet<String>()

        for (exam in exams) {
            val startAt = exam.startAt ?: continue
            val sameDayExpireAt = startAt + EXAM_REMINDER_AFTER_START_MS
            if (sameDayExpireAt <= nowMs) continue
            val dedupeKey = "$startAt|${cleanText(exam.course)}|${cleanText(exam.location)}"
            if (!seenKeys.add(dedupeKey)) continue
            groups.getOrPut(startAt) { mutableListOf() }.add(exam)
        }

        val events = mutableListOf<FocusEvent>()
        for ((startAt, group) in groups) {
            val names = group.map { it.course }.filter { it.isNotEmpty() }.distinct()
            val dayBeforeAt = Instant.ofEpochMilli(startAt).atZone(zone)
                .minusDays(1).toInstant().toEpochMilli()
            val dayBeforeExpireAt = dayBeforeAt + 10 * 60_000L
            val sameDayExpireAt = startAt + EXAM_REMINDER_AFTER_START_MS
            val groupEndAt = max(
                startAt + 60 * 60_000L,
                group.maxOfOrNull { it.endAt ?: 0L } ?: 0L,
            )
            val subjectLabel = names.joinToString("、").ifEmpty { "考试提醒" }
            val detail = examReminderDetail(group)
            val firstStartClock = group.firstOrNull()?.time?.substringBefore("-")?.trim().orEmpty()

            if (dayBeforeExpireAt > nowMs) {
                events.add(
                    FocusEvent(
                        id = "exam-day-$startAt",
                        kind = "exam-day",
                        title = "明日考试提醒",
                        content = detail,
                        startAt = startAt,
                        endAt = groupEndAt,
                        notifyAt = dayBeforeAt,
                        expireAt = dayBeforeExpireAt,
                        chipLeft = "明日有考试安排",
                        chipRight = "",
                        chipBadge = firstStartClock,
                        examCount = group.size,
                    )
                )
            }
            if (sameDayExpireAt > nowMs) {
                events.add(
                    FocusEvent(
                        id = "exam-soon-$startAt",
                        kind = "exam-soon",
                        title = "考试即将开始",
                        content = detail,
                        startAt = startAt,
                        endAt = groupEndAt,
                        notifyAt = startAt - safeLead * 60_000L,
                        expireAt = sameDayExpireAt,
                        chipLeft = subjectLabel,
                        chipRight = if (safeLead == 0) "现在开考" else "${safeLead}分钟后开考",
                        chipBadge = firstStartClock,
                        examCount = group.size,
                    )
                )
            }
        }
        return events.sortedBy { it.notifyAt }
    }

    fun normalizeExams(
        records: List<JSONObject>,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ExamRecord> {
        val list = records.mapIndexed { idx, obj -> normalizeExam(obj, idx, "official", zone) }
            .filter { it.date.isNotEmpty() || it.time.isNotEmpty() || it.location.isNotEmpty() || it.course != "未命名考试" }
        return sortExams(list, nowMs, zone)
    }

    fun normalizeCustomExams(
        records: List<JSONObject>,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ExamRecord> {
        val list = records.mapIndexed { idx, obj -> normalizeExam(obj, idx, "custom", zone) }
            .filter { it.course != "未命名考试" && (it.date.isNotEmpty() || it.time.isNotEmpty() || it.location.isNotEmpty()) }
        return sortExams(list, nowMs, zone)
    }

    fun mergeExamLists(
        officialExams: List<ExamRecord>,
        customExams: List<ExamRecord>,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ExamRecord> = sortExams(officialExams + customExams, nowMs, zone)

    fun parseExamResponse(
        text: String,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ExamRecord> {
        val trimmed = text.removePrefix("\uFEFF").trim()
        val rowsArray: JSONArray = when {
            trimmed.startsWith("[") -> try { JSONArray(trimmed) } catch (_: Exception) { null }
            trimmed.startsWith("{") -> {
                val obj = try { JSONObject(trimmed) } catch (_: Exception) {
                    throw IllegalArgumentException("考试接口返回了无法识别的数据格式")
                }
                obj.optJSONArray("rows")
                    ?: obj.optJSONObject("data")?.optJSONArray("rows")
                    ?: obj.optJSONArray("data")
                    ?: run {
                        val msg = cleanText(obj.opt("message") ?: obj.opt("msg"))
                        throw IllegalArgumentException(msg.ifEmpty { "考试接口返回了无法识别的数据格式" })
                    }
            }
            else -> throw IllegalArgumentException("考试接口返回了无法识别的数据格式")
        } ?: throw IllegalArgumentException("考试接口返回了无法识别的数据格式")

        val records = buildList(rowsArray.length()) {
            for (i in 0 until rowsArray.length()) {
                rowsArray.optJSONObject(i)?.let { add(it) }
            }
        }
        return normalizeExams(records, nowMs, zone)
    }
}
