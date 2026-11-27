package top.nyqking.kb

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * App 和桌面小组件共用的课表与时间推算，数据格式与网页使用的接口一致。
 */
class Schedule(
    val courses: List<Course>,
    private val periods: Map<Int, Period>,
    private val termMonday: LocalDate?,
    private val mustAll: Map<String, String>,
    private val mustOne: Map<String, String>,
    val extra: List<String> = emptyList(),
    val calendar: SchoolCalendar = SchoolCalendar.EMPTY,
    val exams: List<Exam> = emptyList(),
) {
    /** 考试安排；时间还没公布时 date/start/end 为 null */
    data class Exam(
        val name: String,
        val title: String,
        val date: LocalDate?,
        val start: LocalTime?,
        val end: LocalTime?,
        val room: String,
        val seat: String,
        val campus: String,
    ) {
        val startAt: LocalDateTime? get() = if (date != null && start != null) date.atTime(start) else null
        val endAt: LocalDateTime? get() = if (date != null && end != null) date.atTime(end) else startAt
    }

    /** 还没结束的考试（含未公布时间的），按时间排好，未公布的排最后 */
    fun upcomingExams(now: LocalDateTime): List<Exam> =
        exams.filter { e -> e.endAt?.isAfter(now) ?: true }
            .sortedWith(compareBy<Exam> { it.startAt == null }.thenBy { it.startAt })

    data class Course(
        val name: String,
        val room: String,
        val teacher: String,
        val day: Int, // 1 = 周一
        val startSection: Int,
        val endSection: Int,
        val weeks: Set<Int>,
        val weeksText: String = "",
        val campus: String = "",
        val credit: String = "",
        val assessment: String = "",
        val classGroup: String = "",
    )

    data class Period(val start: LocalTime, val end: LocalTime)

    data class Mark(val single: Boolean, val reason: String)

    data class Slot(val course: Course, val date: LocalDate, val week: Int, val start: LocalTime, val end: LocalTime) {
        val startAt: LocalDateTime get() = date.atTime(start)
        val endAt: LocalDateTime get() = date.atTime(end)
    }

    val maxWeek = courses.maxOfOrNull { it.weeks.maxOrNull() ?: 1 } ?: 1
    val daysPerWeek = if (courses.any { it.day > 5 }) 7 else 5
    private val orderedPeriods by lazy {
        val scheduledSections = courses.flatMap { it.startSection..it.endSection }
        val sections = if (periods.isNotEmpty()) periods.keys + scheduledSections else (1..FALLBACK_PERIODS.size) + scheduledSections
        return@lazy sections.distinct().sorted().map { it to period(it) }
    }

    fun weekOf(date: LocalDate): Int? =
        termMonday?.let { Math.floorDiv(ChronoUnit.DAYS.between(it, date), 7L).toInt() + 1 }

    fun dateOf(week: Int, day: Int): LocalDate? =
        termMonday?.plusDays((week - 1) * 7L + day - 1)

    fun currentDisplayWeek(date: LocalDate): Int {
        val week = weekOf(date) ?: return 1
        return (week + if (date.dayOfWeek.value > daysPerWeek) 1 else 0).coerceIn(1, maxWeek)
    }

    fun coursesIn(week: Int): List<Course> = courses.filter { week in it.weeks }

    fun isAfterTerm(date: LocalDate): Boolean = weekOf(date)?.let { it > maxWeek } ?: false

    /** 校历里这一天的安排（放假 / 调休补课），没有特别安排时为 null */
    fun dayInfo(date: LocalDate): SchoolCalendar.Day? = calendar[date]

    /**
     * 某一天实际要上的课，按节次排好；不在学期内（或不知道开学日期）时为空。
     * 放假的日子为空；调休补课的日子上「被替代那一天」的课，Slot.week 是那一天的周次（标记跟着走）。
     */
    fun slotsOn(date: LocalDate): List<Slot> {
        val info = calendar[date]
        if (info?.off == true) return emptyList()
        return plannedSlots(info?.asDate ?: date).map { it.copy(date = date) }
    }

    /** 不看校历、原本排在这一天的课 */
    fun plannedSlots(date: LocalDate): List<Slot> {
        val w = weekOf(date) ?: return emptyList()
        if (w < 1 || w > maxWeek) return emptyList()
        val day = date.dayOfWeek.value
        return courses.filter { it.day == day && w in it.weeks }
            .sortedBy { it.startSection }
            .map { Slot(it, date, w, period(it.startSection).start, period(it.endSection).end) }
    }

    /** 周课表一格：显示在第 [column] 列；[course]/[week] 是原课程和它所属周次（打开详情、标记用） */
    data class WeekItem(val course: Course, val week: Int, val column: Int, val cancelled: Boolean, val makeup: Boolean)

    /**
     * 周课表的内容（已按校历处理）：
     * - 放假那天的课仍画在原位，但 cancelled=true；
     * - 调休补课那天画上被替代那一天的课，makeup=true；
     * columns 至少是 [daysPerWeek]，周末有补课时扩到 7。
     */
    data class WeekView(
        val items: List<WeekItem>,
        val columns: Int,
        val offDays: Map<Int, String>,
        val makeupDays: Map<Int, LocalDate>,
    ) {
        /** 给沿用 Course.day 排版的老代码：把补课的课挪到它显示的那一列 */
        val displayCourses: List<Course> get() = items.map { if (it.course.day == it.column) it.course else it.course.copy(day = it.column) }

        fun itemFor(display: Course): WeekItem? = items.firstOrNull {
            it.column == display.day && it.course.name == display.name && it.course.startSection == display.startSection &&
                it.course.endSection == display.endSection && it.course.room == display.room
        }
    }

    fun weekView(week: Int): WeekView {
        val items = mutableListOf<WeekItem>()
        val off = mutableMapOf<Int, String>()
        val makeup = mutableMapOf<Int, LocalDate>()
        for (column in 1..7) {
            val date = dateOf(week, column)
            val info = date?.let { calendar[it] }
            val source = info?.asDate
            if (source != null) {
                makeup[column] = source
                val sw = weekOf(source) ?: continue
                courses.filter { it.day == source.dayOfWeek.value && sw in it.weeks }
                    .forEach { items += WeekItem(it, sw, column, cancelled = false, makeup = true) }
                continue
            }
            if (info?.off == true) off[column] = info.name.ifBlank { "放假" }
            courses.filter { it.day == column && week in it.weeks }
                .forEach { items += WeekItem(it, week, column, cancelled = info?.off == true, makeup = false) }
        }
        val used = (items.map { it.column } + makeup.keys).maxOrNull() ?: 0
        return WeekView(items, maxOf(daysPerWeek, if (used > 5) 7 else 5), off, makeup)
    }

    /** 现在正在上的课 */
    fun liveAt(t: LocalDateTime): Slot? =
        slotsOn(t.toLocalDate()).firstOrNull { !t.isBefore(it.startAt) && t.isBefore(it.endAt) }

    /** 从现在往后找下一节还没开始的课，最多看到学期结束 */
    fun nextAfter(t: LocalDateTime): Slot? {
        if (weekOf(t.toLocalDate()) == null) return null
        for (i in 0 until 7 * 30) {
            val d = t.toLocalDate().plusDays(i.toLong())
            if (isAfterTerm(d)) return null
            val hit = slotsOn(d).firstOrNull { i > 0 || t.isBefore(it.startAt) }
            if (hit != null) return hit
        }
        return null
    }

    /** 不得翘课的理由；单节的标记优先于整门课的。没标记返回 null，标了但没写理由返回 "" */
    fun mustReason(s: Slot): String? = markFor(s.course, s.week)?.reason

    fun markFor(course: Course, week: Int): Mark? =
        mustOne[occurrenceKey(course, week)]?.let { Mark(true, it) }
            ?: mustAll[course.name]?.let { Mark(false, it) }

    /** 显示会变的下一个时刻：今天某节课的上课或下课，否则是明天零点 */
    fun nextChangeAfter(t: LocalDateTime): LocalDateTime {
        val today = slotsOn(t.toLocalDate())
        return today.flatMap { listOf(it.startAt, it.endAt) }.filter { it.isAfter(t) }.minOrNull()
            ?: t.toLocalDate().plusDays(1).atStartOfDay()
    }

    /** 一天的全部节次（节次尺用），按节号排好 */
    fun periodList(): List<Pair<Int, Period>> = orderedPeriods

    fun period(n: Int): Period = periods[n] ?: FALLBACK_PERIODS[(n - 1).coerceIn(0, FALLBACK_PERIODS.size - 1)]

    companion object {
        // 学校接口拿不到节次时间时的兜底，和 web/app.js 的 FALLBACK_PERIODS 一样
        private val FALLBACK_PERIODS = listOf(
            "08:00" to "08:40", "08:45" to "09:25", "09:45" to "10:25", "10:30" to "11:10", "11:15" to "11:55",
            "13:00" to "13:40", "13:45" to "14:25", "14:45" to "15:25", "15:30" to "16:10", "16:15" to "16:55",
            "18:00" to "18:40", "18:45" to "19:25", "19:30" to "20:10",
        ).map { (s, e) -> Period(LocalTime.parse(s), LocalTime.parse(e)) }

        val DAY_NAMES = listOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")

        fun occurrenceKey(course: Course, week: Int) = "${course.name}|$week|${course.day}|${course.startSection}"

        /** payload = { data: <课表>, must: { all, one } } */
        fun parse(payload: JSONObject, calendar: SchoolCalendar = SchoolCalendar.EMPTY): Schedule {
            val data = payload.getJSONObject("data")
            val courses = data.getJSONArray("courses").objects().mapNotNull { c ->
                val day = c.optInt("day")
                val first = c.optInt("startSection")
                val last = c.optInt("endSection")
                if (day !in 1..7 || first !in 1..last || last > 48) return@mapNotNull null
                Course(
                    name = c.optString("name"),
                    room = c.optString("room"),
                    teacher = c.optString("teacher"),
                    day = day,
                    startSection = first,
                    endSection = last,
                    weeks = c.optJSONArray("weeks")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 }.toSet() }.orEmpty(),
                    weeksText = c.optString("weeksText"),
                    campus = c.optString("campus"),
                    credit = c.optString("credit"),
                    assessment = c.optString("assessment"),
                    classGroup = c.optString("classGroup"),
                )
            }
            val periods = data.optJSONArray("periods")?.objects()?.mapNotNull { p ->
                runCatching {
                    val number = p.getInt("n")
                    val start = time(p.getString("start"))
                    val end = time(p.getString("end"))
                    require(number in 1..48 && end > start)
                    number to Period(start, end)
                }.getOrNull()
            }?.toMap().orEmpty()
            val monday = data.optJSONObject("calendar")?.optString("start")?.takeIf { it.isNotEmpty() }?.let {
                runCatching { LocalDate.parse(it).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }.getOrNull()
            }
            val must = payload.optJSONObject("must")
            val extra = data.optJSONArray("extra")?.let { array ->
                (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
            }.orEmpty()
            val exams = data.optJSONArray("exams")?.objects()?.mapNotNull { e ->
                val name = e.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Exam(
                    name = name,
                    title = e.optString("exam"),
                    date = e.optString("date").takeIf { it.isNotEmpty() && it != "null" }?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                    start = e.optString("start").takeIf { it.isNotEmpty() && it != "null" }?.let { runCatching { time(it) }.getOrNull() },
                    end = e.optString("end").takeIf { it.isNotEmpty() && it != "null" }?.let { runCatching { time(it) }.getOrNull() },
                    room = e.optString("room"),
                    seat = e.optString("seat"),
                    campus = e.optString("campus"),
                )
            }.orEmpty()
            return Schedule(courses, periods, monday, must?.optJSONObject("all").strings(), must?.optJSONObject("one").strings(), extra, calendar, exams)
        }

        // 教务给的时间可能是 "8:00"
        private fun time(s: String): LocalTime {
            val (h, m) = s.trim().split(":").map { it.toInt() }
            return LocalTime.of(h, m)
        }

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

        private fun JSONObject?.strings(): Map<String, String> =
            this?.keys()?.asSequence()?.associateWith { if (isNull(it)) "" else optString(it) }.orEmpty()
    }
}
