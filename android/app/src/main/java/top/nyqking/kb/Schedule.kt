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
) {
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

    /** 某一天的课，按节次排好；不在学期内（或不知道开学日期）时为空 */
    fun slotsOn(date: LocalDate): List<Slot> {
        val w = weekOf(date) ?: return emptyList()
        if (w < 1 || w > maxWeek) return emptyList()
        val day = date.dayOfWeek.value
        return courses.filter { it.day == day && w in it.weeks }
            .sortedBy { it.startSection }
            .map { Slot(it, date, w, period(it.startSection).start, period(it.endSection).end) }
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
        fun parse(payload: JSONObject): Schedule {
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
            return Schedule(courses, periods, monday, must?.optJSONObject("all").strings(), must?.optJSONObject("one").strings(), extra)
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
