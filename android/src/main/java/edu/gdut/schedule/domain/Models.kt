package edu.gdut.schedule.domain

import java.time.LocalDate

data class PeriodTime(
    val period: Int,
    val start: String,
    val end: String,
)

data class WeekAnchor(
    val week: Int,
    val monday: LocalDate,
)

data class CourseOccurrence(
    val id: String,
    val name: String,
    val teacher: String = "",
    val weekday: Int,
    val periods: List<Int>,
    val startPeriod: Int,
    val endPeriod: Int,
    val week: Int,
    val room: String = "",
    val classes: String = "",
    val teachingType: String = "",
    val content: String = "",
    val source: String = "school", // "school" | "custom"
    val dateKey: String = "",
    val schoolOccurrenceKey: String = "",
    val customRuleId: String? = null,
    val recurring: Boolean = false,
    val recurrenceStart: String? = null,
    val recurrenceEnd: String? = null,
)

data class CustomCourseRule(
    val id: String,
    val name: String,
    val teacher: String = "",
    val room: String = "",
    val startDate: String,
    val endDate: String,
    val repeat: Boolean = false,
    val startPeriod: Int,
    val endPeriod: Int,
    val note: String = "",
    val excludedDates: List<String> = emptyList(),
)

data class HiddenSchoolEntry(
    val key: String,
    val courseName: String = "",
    val week: Int = 0,
    val weekday: Int = 0,
    val dateKey: String = "",
    val periodLabel: String = "",
)

data class CourseConflict(
    val source: String, // "school" | "custom"
    val course: String,
    val dateKey: String,
    val startPeriod: Int,
    val endPeriod: Int,
)

data class ExamRecord(
    val id: String,
    val course: String,
    val date: String = "",
    val dateLabel: String = "日期待定",
    val time: String = "",
    val startAt: Long? = null,
    val endAt: Long? = null,
    val location: String = "",
    val teachers: String = "",
    val campus: String = "",
    val form: String = "",
    val week: String = "",
    val weekday: String = "",
    val periods: String = "",
    val paperNo: String = "",
    val arrangementType: String = "",
    val category: String = "",
    val source: String = "official", // "official" | "custom"
    val createdAt: Long? = null,
)

data class ExamCountdown(
    val ended: Boolean,
    val days: Int?,
    val label: String,
)

data class PeriodRange(
    val startPeriod: Int,
    val endPeriod: Int,
)

data class TaskRecord(
    val id: String,
    val title: String,
    val course: String = "",
    val dueDate: String,
    val dueTime: String = "23:59",
    val dueAt: Long,
    val note: String = "",
    val milestones: List<String> = TaskDomain.TASK_MILESTONES,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val pinnedToIsland: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

data class TaskCountdown(
    val done: Boolean,
    val overdue: Boolean,
    val days: Int?,
    val label: String,
    val level: String, // "done" | "urgent" | "soon" | "normal"
)

data class GradeSplit(
    val key: String, // "usual" | "lab" | "mid" | "final"
    val label: String,
    val score: String,
    val ratio: Double?,
)

data class GradeRecord(
    val course: String,
    val courseCode: String = "",
    val score: String = "",
    val scoreSource: String = "", // "" | "apply" | "estimated"
    val gpaText: String = "",
    val gpa: Double? = null,
    val gpaEstimated: Boolean = false,
    val creditText: String = "",
    val credit: Double? = null,
    val hours: String = "",
    val termCode: String = "",
    val termName: String = "学期未标注",
    val termLabel: String = "学期",
    val termSortKey: Long = 0L,
    val studyMode: String = "",
    val courseCategory: String = "",
    val courseType: String = "",
    val assessmentType: String = "",
    val gradeMethod: String = "",
    val effective: String = "",
    val scoreCode: String = "",
    val scoreNote: String = "",
    val note: String = "",
    val teacher: String = "",
    val publishedAt: String = "",
    val splits: List<GradeSplit> = emptyList(),
)

enum class GradeNatureFilter { ALL, REQUIRED, ELECTIVE }

enum class GradeSortOrder { DEFAULT, SCORE_DESC, SCORE_ASC }

data class GpaSummary(
    val gpa: Double?,
    val credits: Double,
    val includedCount: Int,
    val excludedCount: Int,
)

data class SemesterGradeGroup(
    val key: String,
    val code: String,
    val name: String,
    val label: String,
    val sortKey: Long,
    val grades: List<GradeRecord>,
    val gpa: Double?,
    val credits: Double,
    val includedCount: Int,
    val excludedCount: Int,
    val courseCount: Int,
    val totalCredits: Double,
)

data class GradeSummary(
    val semesters: List<SemesterGradeGroup>,
    val semesterCount: Int,
    val courseCount: Int,
    val detailCount: Int,
    val cumulative: GpaSummary,
)

data class FocusCourseItem(
    val name: String,
    val teacher: String,
    val room: String,
    val startPeriod: Int,
    val endPeriod: Int,
    val startTime: String,
    val endTime: String,
    val source: String,
    val dateKey: String,
)

data class FocusEvent(
    val id: String,
    val kind: String,
    val title: String,
    val content: String,
    val startAt: Long,
    val endAt: Long,
    val notifyAt: Long,
    val expireAt: Long,
    val silent: Boolean = false,
    val timeLabel: String = "",
    val room: String = "",
    val course: String = "",
    val periodLabel: String = "",
    val anchorTitle: String = "",
    val chipLeft: String = "",
    val chipRight: String = "",
    val chipBadge: String = "",
    val dateKey: String = "",
    val source: String = "",
    val taskId: String = "",
    val targetDate: String = "",
    val examCount: Int = 0,
    val courses: List<FocusCourseItem> = emptyList(),
    val courseNames: List<String> = emptyList(),
)

data class CalendarSyncEvent(
    val kind: String, // "course" | "exam" | "task"
    val title: String,
    val location: String,
    val description: String,
    val startAt: Long,
    val endAt: Long,
    val reminderMinutes: Int? = null,
    val reminderMinutesList: List<Int>? = null,
    val taskId: String = "",
)

enum class ThemeMode(val wire: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromWire(value: String?): ThemeMode =
            entries.firstOrNull { it.wire == value } ?: SYSTEM
    }
}

enum class WeekendMode(val wire: String) {
    AUTO("auto"),
    SHOW("show"),
    HIDE("hide"),
    ;

    companion object {
        fun fromWire(value: String?): WeekendMode =
            entries.firstOrNull { it.wire == value } ?: AUTO
    }
}

data class ReminderSettings(
    val leadMinutes: Int = 30,
    val examLeadMinutes: Int = 30,
    val afterStartMinutes: Int = 5,
    val dailyReminderTime: String = "18:00",
    val dailyDisplayMinutes: Int = 10,
)

data class BackgroundSettings(
    val type: String = "default", // "default" | "image" | "video"
    val uri: String = "",
    val scale: Float = 100f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val uiOpacity: Int = 70, // 0..100
    val durationMs: Long = 0L,
    val displayName: String = "",
)

data class CalendarSyncPrefs(
    val includeCourses: Boolean = true,
    val includeExams: Boolean = true,
    val includeTasks: Boolean = true,
    val selectedCalendarId: Long = -1L,
    val dedupNativeWhenCalendar: Boolean = true,
)

data class SyncDiffSummary(
    val addedExams: List<ExamRecord> = emptyList(),
    val addedGrades: List<GradeRecord> = emptyList(),
) {
    val hasChanges: Boolean get() = addedExams.isNotEmpty() || addedGrades.isNotEmpty()
}
