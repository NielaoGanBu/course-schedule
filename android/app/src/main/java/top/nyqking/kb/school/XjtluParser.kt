package top.nyqking.kb.school

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * 西交利物浦大学（西浦）：课表在 e-Bridge 里的 TimetablePlus，接口直接返回 JSON。
 *
 * 和国内教务不一样的三处：
 * - 没有「第几节」，只有钟点（UTC 时间，要换成北京时间）。这里按整点把一天切成一小时一节；
 * - 周次是「教学周」，放假的那周（秋季学期的国庆周）不算，所以要换成 App 用的自然周；
 * - 个人课表地址里带一串 64 位的个人编号（hash），拿着它不用登录就能看课表，等于一把钥匙：
 *   只在内存里用一次，不写进诊断、日志和保存的课表。
 */
internal data class TeachingCalendar(
    val term: TermGuess,
    /** 第 1 教学周的周一 */
    val firstMonday: LocalDate,
    /** 不上课的自然周（从第 1 教学周那周算第 1 周） */
    val skipped: Set<Int>,
    val teachingWeeks: Int,
) {
    /** 第 [teaching] 教学周 → 第几自然周 */
    fun naturalWeek(teaching: Int): Int {
        var natural = 0
        var counted = 0
        while (counted < teaching) {
            natural++
            if (natural !in skipped) counted++
        }
        return natural
    }

    val lastDay: LocalDate get() = firstMonday.plusWeeks(naturalWeek(teachingWeeks).toLong()).minusDays(1)
}

object XjtluParser {
    private val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    /**
     * 西浦公布的教学周（来自校历）。新学期的校历出来后在这里加一行。
     * 秋季学期第 4 周是国庆，不算教学周。
     */
    internal val CALENDARS = listOf(
        TeachingCalendar(TermGuess(2025, 1), LocalDate.of(2025, 9, 8), setOf(4), 13),
        TeachingCalendar(TermGuess(2025, 2), LocalDate.of(2026, 3, 2), emptySet(), 13),
        TeachingCalendar(TermGuess(2026, 1), LocalDate.of(2026, 9, 7), setOf(4), 13),
    )

    private val HASH_PATTERNS = listOf(
        Regex("timetableplus\\.xjtlu\\.edu\\.cn/pt/?#/([0-9a-fA-F]{64})(?![0-9a-fA-F])"),
        Regex("/ptapi/api/enrollment/hash/([0-9a-fA-F]{64})(?![0-9a-fA-F])"),
        Regex("/pt/?#/([0-9a-fA-F]{64})(?![0-9a-fA-F])"),
    )

    /** 从页面网址、页面 HTML（e-Bridge 课表页里嵌着 TimetablePlus 的 iframe）里找个人编号 */
    fun findHash(vararg texts: String?): String? {
        for (raw in texts) {
            if (raw.isNullOrEmpty()) continue
            val text = raw.replace("\\/", "/").replace("&#47;", "/").replace("&#x2F;", "/").replace("%2F", "/").replace("%23", "#")
            for (p in HASH_PATTERNS) p.find(text)?.let { return it.groupValues[1].lowercase() }
        }
        return null
    }

    /** 课表接口地址。含个人编号，只能拿来请求，不能记录 */
    fun activityUrl(hash: String, withRange: Boolean): String =
        "https://timetableplus.xjtlu.edu.cn/ptapi/api/enrollment/hash/$hash/activity" + if (withRange) "?start=1&end=20" else ""

    /** 今天该用哪一学期：在某学期的教学周前三周到结束后五周内，就用它；否则按日期推测，可能没有对照表 */
    internal fun pickTerm(today: LocalDate): Pair<TermGuess, TeachingCalendar?> {
        CALENDARS.firstOrNull { !today.isBefore(it.firstMonday.minusWeeks(3)) && !today.isAfter(it.lastDay.plusWeeks(5)) }
            ?.let { return it.term to it }
        val guess = Terms.byDate(today)
        return guess to CALENDARS.firstOrNull { it.term == guess }
    }

    /** 接口返回不是 JSON 数组时（多半是登录页或报错页） */
    fun looksLikeTimetable(body: String): Boolean = activities(body) != null

    private fun activities(body: String): JSONArray? = runCatching {
        when (val v = JSONTokener(body.trim()).nextValue()) {
            is JSONArray -> v
            is JSONObject -> v.optJSONArray("data") ?: v.optJSONArray("activities") ?: v.optJSONArray("result")
            else -> null
        }
    }.getOrNull()

    private fun str(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (!o.has(k) || o.isNull(k)) continue
            val v = o.opt(k) ?: continue
            val s = when (v) {
                is JSONArray -> (0 until v.length()).map { v.opt(it) }.joinToString("、") { (it as? JSONObject)?.optString("name") ?: it.toString() }
                else -> v.toString()
            }.trim()
            if (s.isNotEmpty() && s != "null") return s
        }
        return ""
    }

    /** "2000-01-01T01:00:00Z" 是 UTC，换成北京时间；"09:00" 这种不带时区的当作北京时间 */
    internal fun clock(raw: String): LocalTime? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        runCatching { return Instant.parse(s).atZone(ZONE).toLocalTime() }
        runCatching { return OffsetDateTime.parse(s).atZoneSameInstant(ZONE).toLocalTime() }
        runCatching { return java.time.LocalDateTime.parse(s).toLocalTime() }
        Regex("^(\\d{1,2}):(\\d{2})(?::\\d{2})?$").find(s)?.let {
            val h = it.groupValues[1].toInt(); val m = it.groupValues[2].toInt()
            if (h in 0..23 && m in 0..59) return LocalTime.of(h, m)
        }
        return null
    }

    private fun campusOf(prefix: String) = when (prefix.uppercase()) {
        "SIP" -> "独墅湖校区"
        "TC" -> "太仓校区"
        else -> prefix
    }

    private class Entry(
        val name: String, val code: String, val teacher: String, val room: String, val campus: String,
        val day: Int, val start: LocalTime, val end: LocalTime, val teachingWeeks: List<Int>, val pattern: String, val group: String,
    )

    fun parse(school: School, body: String, today: LocalDate = LocalDate.now(ZONE)): ParseResult {
        val list = activities(body)
            ?: throw ParseException("西浦课表接口返回的不是课表数据。请在 e-Bridge 里重新打开「My Personal Class Timetable」再试。", "XJTLU_NOT_JSON")
        val objects = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        val warnings = mutableListOf<String>()

        val rawDays = objects.mapNotNull { str(it, "scheduledDay", "day", "weekday").toIntOrNull() }
        // 西浦接口 0 = 周一。万一哪天改成 1..7（出现 7 且没有 0），就按 1 = 周一处理
        val oneBased = rawDays.isNotEmpty() && 0 !in rawDays && 7 in rawDays
        if (oneBased) warnings += "接口里的星期像是从 1 开始编号，已按 1 = 周一处理，请核对一下星期。"

        var dropped = 0
        val entries = objects.mapNotNull { o ->
            val dayRaw = str(o, "scheduledDay", "day", "weekday").toIntOrNull()
            val start = clock(str(o, "startTime", "start"))
            val end = clock(str(o, "endTime", "end"))
            val code = str(o, "moduleId", "moduleCode", "module")
            if (dayRaw == null || start == null || end == null || !end.isAfter(start) || code.isEmpty()) {
                dropped++
                return@mapNotNull null
            }
            val type = str(o, "activityType", "type")
            val moduleName = str(o, "moduleName", "moduleTitle", "title")
            val location = str(o, "location", "room")
            val prefix = Regex("^([A-Za-z]{2,4})-").find(location)?.groupValues?.get(1).orEmpty()
            val pattern = str(o, "weekPattern", "weeks")
            Entry(
                name = listOf(moduleName.ifEmpty { code }, type).filter { it.isNotEmpty() }.joinToString(" "),
                code = code,
                teacher = str(o, "staff", "staffName", "teacher").split(',', '，', ';').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("、"),
                room = if (prefix.isNotEmpty()) location.substring(prefix.length + 1).trim() else location,
                campus = if (prefix.isNotEmpty()) campusOf(prefix) else "",
                day = if (oneBased) dayRaw else dayRaw + 1,
                start = start, end = end,
                teachingWeeks = TimetableText.parseWeeks(pattern),
                pattern = pattern,
                group = str(o, "activityName", "groupName", "group"),
            )
        }
        if (dropped > 0) warnings += "有 $dropped 条记录缺星期、时间或课程代码，已跳过。"
        if (entries.isEmpty()) {
            throw ParseException("西浦课表里这个学期没有排课记录。如果 TimetablePlus 网页里其实有课，请把诊断报告发给开发者。", "EMPTY")
        }

        // 一小时一节：最早的课所在的整点是第 1 节（最晚从 9 点开始算，和西浦的作息一致）
        val baseHour = minOf(9, entries.minOf { it.start.hour })
        val lastHour = entries.maxOf { (it.end.toSecondOfDay() / 60 - 1) / 60 }
        val offHour = entries.count { it.start.minute != 0 }
        if (offHour > 0) warnings += "有 $offHour 门次课不是整点开始，已放进开始时间所在的那一节，具体时间以学校为准。"
        val endsAt50 = entries.count { it.end.minute == 50 } * 2 >= entries.size
        val periods = (baseHour..lastHour).map { h ->
            val end = if (endsAt50) String.format(java.util.Locale.ROOT, "%02d:50", h) else if (h >= 23) "23:59" else String.format(java.util.Locale.ROOT, "%02d:00", h + 1)
            RawPeriod(h - baseHour + 1, String.format(java.util.Locale.ROOT, "%02d:00", h), end)
        }

        val (term, cal) = pickTerm(today)
        if (cal == null) {
            warnings += "App 里还没有这个学期的西浦教学周对照表，周次暂时按教学周连续排。国庆、春假等放假周前后可能对不上，请在下面核对「今天是第几周」。"
        } else if (cal.skipped.isNotEmpty()) {
            val after = cal.skipped.min()
            warnings += "周次已换成自然周：第 $after 周放假不上课，所以从那以后 App 里的周数比西浦的教学周大 1。"
        }
        val noWeeks = entries.count { it.teachingWeeks.isEmpty() }
        if (noWeeks > 0) warnings += "有 $noWeeks 门次课没写上课周，已跳过。"

        val courses = entries.filter { it.teachingWeeks.isNotEmpty() }.map { e ->
            val natural = if (cal == null) e.teachingWeeks else e.teachingWeeks.map { cal.naturalWeek(it) }
            val startSection = e.start.hour - baseHour + 1
            val endSection = maxOf(startSection, (e.end.toSecondOfDay() / 60 - 1) / 60 - baseHour + 1)
            val weeksText = TimetableText.weeksText(natural).let { t ->
                if (natural != e.teachingWeeks) "$t（西浦教学周 ${TimetableText.weeksText(e.teachingWeeks)}）" else t
            }
            RawCourse(
                name = e.name, code = e.code, teacher = e.teacher, room = e.room, campus = e.campus,
                day = e.day, startSection = startSection, endSection = endSection,
                weeks = natural, weeksText = weeksText, classGroup = e.group,
                startTime = e.start.toString(), endTime = e.end.toString(),
            )
        }
        ScheduleJson.requireCourses(courses, "西浦课表里的课都没有上课周信息。")
        val calendar = cal?.let { it.firstMonday.toString() to it.lastDay.toString() }
        val data = ScheduleJson.build(school, term, courses, periods = periods, calendar = calendar)
        return ParseResult(
            data, warnings,
            linkedMapOf(
                "跳过" to (dropped + noWeeks).toString(),
                "跳过原因" to "缺时间或课程代码×$dropped，缺周次×$noWeeks",
                "接口记录数" to objects.size.toString(),
                "第1节" to String.format(java.util.Locale.ROOT, "%02d:00", baseHour),
                "节数" to periods.size.toString(),
                "教学周对照" to (if (cal != null) "有（${cal.term.label}）" else "没有"),
            ),
        )
    }
}
