package top.nyqking.kb.school

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

/**
 * 把各家教务系统返回的课表整理成和服务器 /api/schedule 一样的格式，App 其他部分不用知道课表从哪来。
 * 只用 org.json 和 java.time，不依赖 Android，单元测试可以直接跑。
 *
 * 输出：{ term:{xnm,xqm}, courses:[…], extra:[…], periods:[…]|null, calendar:{start,end}|null, exams:null,
 *        fetchedAt, school, source }
 * xqm 兼容旧版展示，rawTermCode 保留选课系统原始值，供本地归档使用。
 */
class ParseException(message: String, val code: String, val stats: Map<String, String> = emptyMap()) : Exception(message)

/** 解析结果，stats / warnings 只放计数和结构信息，会写进诊断报告，不能放课名以外的个人信息 */
class ParseResult(val data: JSONObject, val warnings: List<String>, val stats: Map<String, String>) {
    val courseCount: Int get() = data.optJSONArray("courses")?.length() ?: 0
}

data class TermGuess(val year: Int, val index: Int) {
    /** App 内部学期代码 */
    val appCode: String get() = when (index) { 2 -> "12"; 3 -> "16"; else -> "3" }
    val label: String get() = "$year-${year + 1} 学年第 $index 学期"
}

object Terms {
    /** 8 月到次年 1 月算第一学期，2 到 7 月算第二学期（和上理服务端的 defaultTerm 一致） */
    fun byDate(date: LocalDate = LocalDate.now(top.nyqking.kb.SCHOOL_ZONE)): TermGuess = when {
        date.monthValue >= 8 -> TermGuess(date.year, 1)
        date.monthValue == 1 -> TermGuess(date.year - 1, 1)
        else -> TermGuess(date.year - 1, 2)
    }

    /** 学期名称里的“1 / 一 / 秋”等 → 第几学期 */
    fun indexFromName(name: String): Int? {
        val s = name.trim()
        return when {
            Regex("^[1一]$|第[1一]|秋|上学期").containsMatchIn(s) -> 1
            Regex("^[2二]$|第[2二]|春|下学期").containsMatchIn(s) -> 2
            Regex("^[3三]$|第[3三]|夏|小学期|短学期").containsMatchIn(s) -> 3
            else -> null
        }
    }
}

object TimetableText {
    /** "1-8周,10-16周(双)"、"5周"、"1-15周(单)"、"1,3,5(周)" → 升序周数组 */
    fun parseWeeks(text: String?): List<Int> {
        if (text.isNullOrBlank()) return emptyList()
        val weeks = sortedSetOf<Int>()
        for (raw in text.split(',', '，', '、', ';', '；')) {
            val part = raw.trim()
            if (part.isEmpty()) continue
            val odd = part.contains('单')
            val even = part.contains('双')
            val m = Regex("(\\d+)\\s*(?:[-–—~至]\\s*(\\d+))?").find(part) ?: continue
            val start = m.groupValues[1].toIntOrNull() ?: continue
            val end = if (m.groupValues[2].isEmpty()) start else m.groupValues[2].toIntOrNull() ?: continue
            if (start !in 1..60 || end !in start..60) continue
            for (w in start..end) {
                if (odd && w % 2 == 0) continue
                if (even && w % 2 == 1) continue
                weeks += w
            }
        }
        return weeks.toList()
    }

    /** 逗号等分隔的是独立节段，不能把 1-2,5-6 中间的空档补上。 */
    fun sectionRanges(text: String?): List<Pair<Int, Int>> =
        text.orEmpty().split(',', '，', '、', ';', '；').mapNotNull { part ->
            val nums = Regex("[0-9]+").findAll(part).mapNotNull { it.value.toIntOrNull() }.toList()
            if (nums.isEmpty() || nums.any { it !in 1..30 }) null else nums.min() to nums.max()
        }.distinct()

    fun parseSections(text: String?) = sectionRanges(text).singleOrNull()

    /** 周数组 → "1-8,10-16周" */
    fun weeksText(weeks: Collection<Int>): String {
        val sorted = weeks.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var prev = start
        fun flush() { parts += if (start == prev) "$start" else "$start-$prev" }
        for (w in sorted.drop(1)) {
            if (w == prev + 1) { prev = w; continue }
            flush(); start = w; prev = w
        }
        flush()
        return parts.joinToString(",") + "周"
    }

    fun decodeEntities(s: String): String = s
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: "" }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: "" }
        .replace("&amp;", "&")

    fun stripTags(html: String): String =
        decodeEntities(html.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), ""))
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** 课表里的时间写法“8:00”“08:00” → “08:00” */
    fun hm(text: String): String? {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").find(text.trim()) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h > 23 || min > 59) return null
        return "%02d:%02d".format(h, min)
    }

    fun options(html: String, nameOrId: String): List<TermOption> {
        val key = Regex.escape(nameOrId)
        val select = Regex("""(?is)<select\b[^>]*\s(?:name|id)\s*=\s*(?:"$key"|'$key'|$key(?=[\s>]))[^>]*>(.*?)</select\s*>""")
            .find(html)?.groupValues?.get(1) ?: return emptyList()
        val value = Regex("""(?i)\svalue\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
        val selected = Regex("""(?i)\sselected(?=[\s=]|$)""")
        return Regex("""(?is)<option\b([^>]*)>(.*?)(?=</?option\b|$)""").findAll(select).mapNotNull { match ->
            val attrs = match.groupValues[1]
            if (Regex("""(?i)\sdisabled(?=[\s=]|$)""").containsMatchIn(attrs)) return@mapNotNull null
            val code = value.find(attrs)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
                ?: return@mapNotNull null
            TermOption(code, stripTags(match.groupValues[2]).trim().ifEmpty { code }, selected.containsMatchIn(attrs))
        }.toList().distinctBy { it.code }
    }

    fun selectedOption(html: String, nameOrId: String): String? =
        options(html, nameOrId).firstOrNull { it.selected }?.code

}

/** 课程中间格式，最后统一转 JSON */
internal data class RawCourse(
    val name: String,
    val code: String = "",
    val teacher: String = "",
    val room: String = "",
    val campus: String = "",
    val day: Int,
    val startSection: Int,
    val endSection: Int,
    val weeks: List<Int>,
    val weeksText: String = "",
    val credit: String = "",
    val assessment: String = "",
    val classGroup: String = "",
    val startTime: String? = null,
    val endTime: String? = null,
    val note: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name)
        .put("code", code)
        .put("teacher", teacher)
        .put("room", room)
        .put("campus", campus)
        .put("day", day)
        .put("startSection", startSection)
        .put("endSection", endSection)
        .put("weeks", JSONArray(weeks))
        .put("weeksText", weeksText.ifEmpty { TimetableText.weeksText(weeks) })
        .put("credit", credit)
        .put("assessment", assessment)
        .put("classGroup", classGroup)
        .put("startTime", startTime)
        .put("endTime", endTime)
        .put("note", note.takeIf { it.isNotBlank() })
}

internal data class RawPeriod(val n: Int, val start: String, val end: String, val part: String = "")

internal object ScheduleJson {
    fun build(
        school: School,
        term: TermGuess,
        courses: List<RawCourse>,
        extra: List<String> = emptyList(),
        periods: List<RawPeriod>? = null,
        calendar: Pair<String, String>? = null,
        rawTermCode: String? = null,
    ): JSONObject {
        val sorted = courses
            .filter { it.name.isNotBlank() && it.weeks.isNotEmpty() && it.day in 1..7 && it.startSection in 1..30 && it.endSection >= it.startSection }
            .distinct()
            .sortedWith(compareBy<RawCourse> { it.day }.thenBy { it.startSection }.thenBy { it.name })
        requireCourses(sorted, "没有可用的排课记录，请确认学期。")
        return JSONObject()
            .put("term", JSONObject().put("xnm", term.year.toString()).put("xqm", term.appCode))
            .put("rawTermCode", rawTermCode)
            .put("scheduleId", java.util.UUID.randomUUID().toString())
            .put("customSite", school.host.takeIf { school.custom })
            .put("courses", JSONArray(sorted.map { it.toJson() }))
            .put("extra", JSONArray(extra))
            .put("periods", periods?.takeIf { it.isNotEmpty() }?.let { list ->
                JSONArray(list.map { JSONObject().put("n", it.n).put("start", it.start).put("end", it.end).put("part", it.part) })
            } ?: JSONObject.NULL)
            .put("calendar", calendar?.let { JSONObject().put("start", it.first).put("end", it.second) } ?: JSONObject.NULL)
            .put("exams", JSONObject.NULL)
            .put("fetchedAt", Instant.now().toString())
            .put("school", school.id)
            .put("source", school.system.name)
    }

    fun requireCourses(courses: List<RawCourse>, hint: String) {
        if (courses.isEmpty()) throw ParseException("没有识别到任何课程。$hint", "EMPTY")
    }
}

// ---------------------------------------------------------------- 正方

object ZhengfangParser {
    // Android 的 optString 会把显式 JSON null 转为字符串 "null"。
    private fun JSONObject.trimmedString(key: String): String =
        if (isNull(key)) "" else optString(key).trim()

    fun options(html: String) = TermOptions(
        TimetableText.options(html, "xnm").filter { it.code.matches(Regex("20[0-9]{2}")) },
        TimetableText.options(html, "xqm").filter { it.code.matches(Regex("[A-Za-z0-9_-]{1,24}")) },
    )

    fun selectedTerm(indexHtml: String): Pair<String, String>? =
        options(indexHtml).selected()?.let { it.yearCode to it.termCode }

    /** 学期原始代码 → 第几学期 */
    fun termIndex(school: School, xqm: String): Int =
        school.termCodes[xqm] ?: mapOf("3" to 1, "12" to 2, "16" to 3)[xqm] ?: 1

    /** 默认学期 → 学校的原始代码 */
    fun rawCode(school: School, term: TermGuess): String =
        school.termCodes.entries.firstOrNull { it.value == term.index }?.key ?: term.appCode

    fun parse(
        school: School,
        kbJson: String,
        xnm: String,
        xqmRaw: String,
        rjcJson: String? = null,
        areaFiveHtml: String? = null,
    ): ParseResult {
        val raw = try {
            JSONObject(kbJson.trim())
        } catch (_: Exception) {
            throw ParseException("教务返回的不是课表数据，可能还没登录教务系统。", "NOT_JSON")
        }
        val list = raw.optJSONArray("kbList")
            ?: throw ParseException("教务返回的数据里没有课表（kbList）。", "NO_KBLIST")
        val warnings = mutableListOf<String>()
        val courses = mutableListOf<RawCourse>()
        val reasons = linkedMapOf<String, Int>()
        fun skip(reason: String) { reasons[reason] = (reasons[reason] ?: 0) + 1 }
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i)
            if (o == null) { skip("非对象"); continue }
            val ranges = TimetableText.sectionRanges(o.trimmedString("jcs").ifEmpty { o.trimmedString("jc") })
            val day = o.optString("xqj").toIntOrNull()
            if (day == null || day !in 1..7) { skip("星期无效"); continue }
            if (ranges.isEmpty()) { skip("节次无效"); continue }
            if (o.trimmedString("kcmc").isEmpty()) { skip("缺课程名"); continue }
            val zcd = o.trimmedString("zcd")
            val weeks = TimetableText.parseWeeks(zcd)
            if (weeks.isEmpty()) { skip("周次无效"); continue }
            for (sec in ranges) courses += RawCourse(
                name = o.optString("kcmc").trim(),
                code = o.optString("kch_id").ifEmpty { o.optString("kch") }.trim(),
                teacher = o.trimmedString("xm").ifBlank { o.trimmedString("jsxm") },
                room = o.optString("cdmc").trim(),
                campus = o.optString("xqmc").trim(),
                day = day,
                startSection = sec.first,
                endSection = sec.second,
                weeks = weeks,
                weeksText = zcd,
                credit = o.optString("xf").trim(),
                assessment = o.optString("khfsmc").trim(),
                classGroup = o.optString("jxbmc").trim(),
            )
        }
        val skipped = reasons.values.sum()
        val counts = mapOf("解析成功" to (list.length() - skipped).toString(), "跳过" to skipped.toString(),
            "跳过原因" to reasons.entries.joinToString { "${it.key}×${it.value}" }.ifEmpty { "无" })
        if (skipped > 0) warnings += "已跳过 $skipped 条记录（${counts["跳过原因"]}）"
        if (courses.isEmpty()) throw ParseException("没有可用的排课记录，请核对学期或课表格式。", "EMPTY", counts)
        val extra = raw.optJSONArray("sjkList")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { x ->
                x.optString("sjkcgs").ifEmpty { x.optString("qtkcgs") }.ifEmpty { x.optString("kcmc") }.trim()
            }.filter { it.isNotEmpty() }
        }.orEmpty()

        val index = termIndex(school, xqmRaw)
        val term = TermGuess(xnm.toInt(), index)
        val periods = rjcJson?.let { parsePeriods(it) }
        if (rjcJson != null && periods.isNullOrEmpty()) warnings += "节次时间没解析出来"
        val calendar = areaFiveHtml?.let { parseCalendar(it, term) }
        return ParseResult(
            data = ScheduleJson.build(school, term, courses, extra, periods, calendar, xqmRaw),
            warnings = warnings,
            stats = counts + mapOf(
                "记录数" to list.length().toString(),
                "课程数" to courses.size.toString(),
                "实践课" to extra.size.toString(),
                "节次时间" to (periods?.size?.toString() ?: "无"),
                "开学日期" to if (calendar != null) "已读到" else "未读到",
            ),
        )
    }

    internal fun parsePeriods(json: String): List<RawPeriod>? = try {
        val arr = JSONArray(json.trim())
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { x ->
            val n = x.optString("jcmc").toIntOrNull() ?: return@mapNotNull null
            val s = TimetableText.hm(x.optString("qssj")) ?: return@mapNotNull null
            val e = TimetableText.hm(x.optString("jssj")) ?: return@mapNotNull null
            RawPeriod(n, s, e, x.optString("rsdmc"))
        }.filter { it.n > 0 }.sortedBy { it.n }
    } catch (_: Exception) {
        null
    }

    /** 首页“2026-2027学年1学期(2026-09-07至2027-02-19)” */
    internal fun parseCalendar(html: String, term: TermGuess): Pair<String, String>? {
        val text = html.replace(Regex("<[^>]*>|&nbsp;|\\s"), "")
        val dates = Regex("""(\d{4})[-–—]\d{4}学年第?([123一二三])学期[（(](\d{4}-\d{2}-\d{2})[至~～](\d{4}-\d{2}-\d{2})[）)]""")
        for (match in dates.findAll(text)) {
            val (year, semester, start, end) = match.destructured
            if (year.toInt() == term.year && Terms.indexFromName(semester) == term.index) {
                return start to end
            }
        }
        return null
    }
}

// ---------------------------------------------------------------- 树维 EAMS

object EamsParser {
    /** courseTableForStd.action 页面里的学生 ids */
    fun findIds(html: String): String? = listOf(
        Regex("addInput\\(\\s*form\\s*,\\s*[\"']ids[\"']\\s*,\\s*[\"'](\\d+)[\"']"),
        Regex("name=[\"']ids[\"'][^>]*value=[\"'](\\d+)[\"']"),
        Regex("[?&]ids=(\\d+)"),
    ).firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }

    /** 当前学期 id：页面隐藏字段、学期选择控件，或 semester.id cookie 的值 */
    fun findSemesterId(html: String, cookieValue: String? = null): String? = listOf(
        Regex("name=[\"']semester\\.id[\"'][^>]*value=[\"'](\\d+)[\"']"),
        Regex("value=[\"'](\\d+)[\"'][^>]*name=[\"']semester\\.id[\"']"),
        Regex("semesterCalendar\\(\\{[^}]*?value\\s*:\\s*[\"'](\\d+)[\"']", RegexOption.DOT_MATCHES_ALL),
        Regex("[\"']semester\\.id[\"']\\s*,\\s*[\"'](\\d+)[\"']"),
    ).firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) } ?: cookieValue?.takeIf { it.matches(Regex("\\d+")) }

    /** dataQuery.action?dataType=semesterCalendar 返回的学期列表 → id → 学期 */
    fun parseSemesters(text: String): Map<String, TermGuess> {
        val out = linkedMapOf<String, TermGuess>()
        val re = Regex("""\{\s*["']?id["']?\s*:\s*["']?(\d+)["']?\s*,\s*["']?schoolYear["']?\s*:\s*["'](\d{4})-(\d{4})["']\s*,\s*["']?name["']?\s*:\s*["']([^"']*)["']""")
        for (m in re.findAll(text)) {
            val idx = Terms.indexFromName(m.groupValues[4]) ?: continue
            out[m.groupValues[1]] = TermGuess(m.groupValues[2].toInt(), idx)
        }
        return out
    }

    /** 页面文字里的“2025-2026学年1学期”“2025-2026学年第二学期” */
    fun termFromText(text: String): TermGuess? {
        val m = Regex("(\\d{4})-(\\d{4})\\s*学年\\s*(?:度)?\\s*(第?\\s*[1-3一二三]\\s*学期|[春秋夏]季?学期)").find(text) ?: return null
        val idx = Terms.indexFromName(m.groupValues[3].replace(" ", "")) ?: return null
        return TermGuess(m.groupValues[1].toInt(), idx)
    }

    private class Activity(
        val teacher: String,
        val courseName: String,
        val room: String,
        val weeks: String,
        val slots: MutableList<Pair<Int, Int>> = mutableListOf(),
    )

    /** courseTableForStd!courseTable.action 返回的 HTML（里面是 TaskActivity 脚本） */
    fun parse(school: School, html: String, term: TermGuess, semesterId: String? = null): ParseResult {
        val warnings = mutableListOf<String>()
        val unitCount = Regex("unitCount\\s*=\\s*(\\d+)").find(html)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("new\\s+CourseTable\\(\\s*[^,()]+\\s*,\\s*(\\d+)\\s*\\)").find(html)?.groupValues?.get(1)?.toIntOrNull()
                ?.let { total -> if (total % 7 == 0) total / 7 else null }

        data class Event(val pos: Int, val kind: Int, val match: MatchResult)
        val events = mutableListOf<Event>()
        Regex("actTeachers\\s*=\\s*\\[(.*?)\\]\\s*;", RegexOption.DOT_MATCHES_ALL).findAll(html).forEach { events += Event(it.range.first, 0, it) }
        Regex("new\\s+TaskActivity\\s*\\(").findAll(html).forEach { events += Event(it.range.first, 1, it) }
        Regex("index\\s*=\\s*(\\d+)\\s*\\*\\s*unitCount\\s*\\+\\s*(\\d+)").findAll(html).forEach { events += Event(it.range.first, 2, it) }
        Regex("activities\\[(\\d+)\\]\\s*\\[").findAll(html).forEach { events += Event(it.range.first, 3, it) }
        events.sortBy { it.pos }

        val activities = mutableListOf<Activity>()
        var teachers = emptyList<String>()
        var current: Activity? = null
        var badArgs = 0
        for (e in events) {
            when (e.kind) {
                0 -> teachers = Regex("name\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(e.match.groupValues[1])
                    .map { unescapeJs(it.groupValues[1]) }.toList()
                1 -> {
                    val args = splitArgs(html, e.match.range.last + 1)
                    val act = activityFrom(args, teachers)
                    if (act == null) badArgs++ else activities += act
                    current = act
                }
                2 -> current?.slots?.add(e.match.groupValues[1].toInt() to e.match.groupValues[2].toInt())
                3 -> if (unitCount != null && unitCount > 0) {
                    val idx = e.match.groupValues[1].toInt()
                    current?.slots?.add(idx / unitCount to idx % unitCount)
                }
            }
        }
        if (badArgs > 0) warnings += "有 $badArgs 条排课脚本参数认不出来"
        val courses = toCourses(activities, warnings)
        ScheduleJson.requireCourses(
            courses,
            if (events.none { it.kind == 1 }) "页面里没有课表脚本（TaskActivity），可能打开的不是课表页。" else "课表脚本格式和预期不一样。",
        )
        val periods = periodsFromHtml(html, unitCount)
        return ParseResult(
            data = ScheduleJson.build(school, term, courses, periods = periods, rawTermCode = semesterId ?: findSemesterId(html)),
            warnings = warnings,
            stats = mapOf(
                "跳过" to badArgs.toString(), "跳过原因" to "脚本参数无效×$badArgs",
                "排课脚本" to events.count { it.kind == 1 }.toString(),
                "课程数" to courses.size.toString(),
                "每天节数" to (unitCount?.toString() ?: "未知"),
                "节次时间" to (periods?.size?.toString() ?: "无"),
            ),
        )
    }

    /**
     * 「读取当前页面」时，页面 JS 里还活着的 table0.activities 直接序列化过来：
     * { unitCount, cells:[{ i, acts:[{ courseName, teacherName, roomName, vaildWeeks }] }] }
     */
    fun parseLive(school: School, live: JSONObject, term: TermGuess, pageHtml: String? = null): ParseResult {
        val warnings = mutableListOf<String>()
        val unitCount = live.optInt("unitCount", 0).takeIf { it > 0 }
            ?: throw ParseException("页面里的课表对象缺少每天节数（unitCount）。", "NO_UNITCOUNT")
        val byKey = linkedMapOf<String, Activity>()
        val cells = live.optJSONArray("cells") ?: JSONArray()
        for (i in 0 until cells.length()) {
            val cell = cells.optJSONObject(i) ?: continue
            val idx = cell.optInt("i", -1).takeIf { it >= 0 } ?: continue
            val acts = cell.optJSONArray("acts") ?: continue
            for (j in 0 until acts.length()) {
                val a = acts.optJSONObject(j) ?: continue
                val weeks = a.optString("vaildWeeks").ifEmpty { a.optString("validWeeks") }
                val key = listOf(a.optString("courseName"), a.optString("teacherName"), a.optString("roomName"), weeks).joinToString("\u0001")
                val act = byKey.getOrPut(key) { Activity(a.optString("teacherName"), a.optString("courseName"), a.optString("roomName"), weeks) }
                act.slots += idx / unitCount to idx % unitCount
            }
        }
        val courses = toCourses(byKey.values.toList(), warnings)
        ScheduleJson.requireCourses(courses, "页面里的课表对象是空的，请确认打开的是课表页并且已经选好学期。")
        val periods = pageHtml?.let { periodsFromHtml(it, unitCount) }
        return ParseResult(
            data = ScheduleJson.build(school, term, courses, periods = periods, rawTermCode = live.optString("semesterId").takeIf { it.matches(Regex("[0-9]{1,12}")) }),
            warnings = warnings,
            stats = mapOf("课程数" to courses.size.toString(), "每天节数" to unitCount.toString(), "来源" to "页面对象"),
        )
    }

    private fun toCourses(activities: List<Activity>, warnings: MutableList<String>): List<RawCourse> {
        val courses = mutableListOf<RawCourse>()
        var noWeeks = 0
        for (a in activities) {
            val weeks = weeksFromBits(a.weeks)
            if (weeks.isEmpty()) noWeeks++
            val (name, code) = splitCourseName(a.courseName)
            for ((day, secs) in a.slots.groupBy({ it.first }, { it.second })) {
                for (range in contiguous(secs.distinct().sorted())) {
                    courses += RawCourse(
                        name = name,
                        code = code,
                        teacher = a.teacher,
                        room = a.room,
                        day = day + 1,
                        startSection = range.first + 1,
                        endSection = range.last + 1,
                        weeks = weeks,
                    )
                }
            }
        }
        if (noWeeks > 0) warnings += "有 $noWeeks 门课的周次认不出来"
        return courses
    }

    /** "01111000…"：第 i 位是第 i 周；个别版本从第 0 位开始算第 1 周 */
    internal fun weeksFromBits(bits: String): List<Int> {
        if (!bits.matches(Regex("[01]{5,}"))) return TimetableText.parseWeeks(bits)
        val shift = if (bits[0] == '1') 1 else 0
        return bits.indices.filter { bits[it] == '1' }.map { it + shift }.filter { it in 1..40 }
    }

    /** "高等数学(A0012.01)" → ("高等数学", "A0012.01") */
    internal fun splitCourseName(text: String): Pair<String, String> {
        val m = Regex("^(.*?)\\s*[(（]([A-Za-z0-9._\\-]{3,})[)）]\\s*$").find(text.trim())
        return if (m != null && m.groupValues[1].isNotBlank()) m.groupValues[1].trim() to m.groupValues[2] else text.trim() to ""
    }

    private fun contiguous(sorted: List<Int>): List<IntRange> {
        if (sorted.isEmpty()) return emptyList()
        val out = mutableListOf<IntRange>()
        var start = sorted[0]
        var prev = start
        for (s in sorted.drop(1)) {
            if (s == prev + 1) { prev = s; continue }
            out += start..prev; start = s; prev = s
        }
        out += start..prev
        return out
    }

    private sealed interface Arg {
        data class Str(val value: String) : Arg
        data class Expr(val text: String) : Arg
    }

    /** 从 TaskActivity( 后面开始，按顶层逗号拆参数，字符串里的逗号和括号不算 */
    private fun splitArgs(src: String, from: Int): List<Arg> {
        val args = mutableListOf<Arg>()
        val cur = StringBuilder()
        var depth = 0
        var quote: Char? = null
        val literal = Regex("^([\"'])((?:\\\\.|(?!\\1).)*)\\1$", RegexOption.DOT_MATCHES_ALL)
        fun push() {
            val raw = cur.toString().trim()
            val m = literal.find(raw)
            args += if (m != null) Arg.Str(unescapeJs(m.groupValues[2])) else Arg.Expr(raw)
            cur.clear()
        }
        var i = from
        val limit = minOf(src.length, from + 4000)
        while (i < limit) {
            val c = src[i]
            if (quote != null) {
                cur.append(c)
                if (c == '\\' && i + 1 < limit) { cur.append(src[i + 1]); i += 2; continue }
                if (c == quote) quote = null
            } else when (c) {
                '"', '\'' -> { quote = c; cur.append(c) }
                '(', '[', '{' -> { depth++; cur.append(c) }
                ')', ']', '}' -> {
                    if (depth == 0) { push(); return args }
                    depth--; cur.append(c)
                }
                ',' -> if (depth == 0) push() else cur.append(c)
                else -> cur.append(c)
            }
            i++
        }
        return args
    }

    private fun activityFrom(args: List<Arg>, teachers: List<String>): Activity? {
        val w = args.indexOfFirst { it is Arg.Str && it.value.matches(Regex("[01]{10,}")) }
        if (w < 4) return null
        fun str(i: Int): String = (args.getOrNull(i) as? Arg.Str)?.value.orEmpty()
        val teacher = when (val t = args.getOrNull(1)) {
            is Arg.Str -> t.value
            is Arg.Expr -> if (t.text.contains("teacher", true) || t.text.contains("Teacher")) teachers.joinToString(",") else ""
            null -> ""
        }
        val name = str(w - 3).ifEmpty { str(3) }
        if (name.isBlank()) return null
        return Activity(teacher = teacher, courseName = name, room = str(w - 1), weeks = str(w))
    }

    private fun unescapeJs(s: String): String = s
        .replace(Regex("\\\\u([0-9a-fA-F]{4})")) { it.groupValues[1].toInt(16).toChar().toString() }
        .replace("\\\"", "\"").replace("\\'", "'").replace("\\n", "\n").replace("\\\\", "\\")

    /** 课表表头里按顺序出现的“08:00-08:45”，个数和每天节数对得上才用 */
    internal fun periodsFromHtml(html: String, unitCount: Int?): List<RawPeriod>? {
        val found = Regex("(\\d{1,2}:\\d{2})\\s*[-~—–至]\\s*(\\d{1,2}:\\d{2})").findAll(html)
            .mapNotNull { m -> TimetableText.hm(m.groupValues[1])?.let { s -> TimetableText.hm(m.groupValues[2])?.let { e -> s to e } } }
            .distinct().toList()
        if (found.size < 4 || found.size > 16) return null
        if (unitCount != null && found.size != unitCount) return null
        if (found.zipWithNext().any { (a, b) -> a.first >= b.first }) return null
        return found.mapIndexed { i, (s, e) -> RawPeriod(i + 1, s, e) }
    }
}

// ---------------------------------------------------------------- 强智

object QiangzhiParser {
    /** xnxq01id 选中的“2025-2026-1” */
    fun selectedTerm(html: String): TermGuess? {
        val v = TimetableText.selectedOption(html, "xnxq01id") ?: return null
        val m = Regex("^(\\d{4})-\\d{4}-([A-Za-z0-9_-]{1,24})$").find(v.trim()) ?: return null
        return TermGuess(m.groupValues[1].toInt(), m.groupValues[2].toIntOrNull() ?: 1)
    }

    private val DAY_NAMES = mapOf('一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '日' to 7, '天' to 7)

    fun parse(school: School, html: String, term: TermGuess): ParseResult {
        val warnings = mutableListOf<String>()
        val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        val table = Regex("<table[^>]*id=[\"'](?:kbtable|timetable)[\"'][^>]*>(.*?)</table>", opts).find(html)?.groupValues?.get(1)
            ?: html.also { warnings += "没找到 id=kbtable 的表格，改为整页查找" }
        val rows = Regex("<tr[^>]*>(.*?)</tr>", opts).findAll(table).map { it.groupValues[1] }.toList()
        val cellRe = Regex("<(t[hd])([^>]*)>(.*?)</t[hd]>", opts)

        var dayColumns: List<Int>? = null
        val courses = mutableListOf<RawCourse>()
        val periods = mutableListOf<RawPeriod>()
        var dataRow = 0
        var kbcontentCount = 0
        var skippedBlocks = 0
        for (row in rows) {
            val cells = cellRe.findAll(row).map { it.groupValues[3] }.toList()
            if (cells.isEmpty()) continue
            val texts = cells.map { TimetableText.stripTags(it) }
            if (dayColumns == null && texts.count { it.contains("星期") || Regex("^周[一二三四五六日天]").containsMatchIn(it) } >= 5) {
                dayColumns = texts.drop(1).map { t ->
                    Regex("(?:星期|周)([一二三四五六日天])").find(t)?.groupValues?.get(1)?.get(0)?.let { DAY_NAMES[it] } ?: 0
                }
                continue
            }
            if (cells.size < 6) continue
            val label = texts[0]
            val labelSections = Regex("\\d{1,2}").findAll(label.substringAfter('(', "").substringBefore(')'))
                .map { it.value.toInt() }.filter { it in 1..20 }.toList()
            val rowSections = labelSections.takeIf { it.isNotEmpty() }?.let { it.min() to it.max() }
                ?: (dataRow * 2 + 1 to dataRow * 2 + 2)
            Regex("(\\d{1,2}:\\d{2})\\s*[-~—–]\\s*(\\d{1,2}:\\d{2})").find(label)?.let { m ->
                val s = TimetableText.hm(m.groupValues[1]); val e = TimetableText.hm(m.groupValues[2])
                if (s != null && e != null) for (n in rowSections.first..rowSections.second) periods += RawPeriod(n, s, e)
            }
            dataRow++
            cells.drop(1).forEachIndexed { col, cellHtml ->
                val day = dayColumns?.getOrNull(col)?.takeIf { it > 0 } ?: (col + 1)
                if (day !in 1..7) return@forEachIndexed
                val contents = Regex("<div[^>]*class=[\"']kbcontent[\"'][^>]*>(.*?)</div>", opts).findAll(cellHtml)
                    .map { it.groupValues[1] }.toList()
                kbcontentCount += contents.size
                for (content in contents) {
                    for (block in content.split(Regex("-{5,}"))) {
                        val parsed = parseBlock(block, day, rowSections)
                        if (parsed.isEmpty() && TimetableText.stripTags(block).isNotBlank()) skippedBlocks++
                        courses += parsed
                    }
                }
            }
        }
        if (dayColumns == null) warnings += "没找到星期表头，按第 1 列是周一处理"
        ScheduleJson.requireCourses(
            courses,
            if (kbcontentCount == 0) "页面里没有课表格子（kbcontent），可能打开的不是「学期理论课表」。" else "课表格子格式和预期不一样。",
        )
        val periodList = periods.distinctBy { it.n }.sortedBy { it.n }.takeIf { it.size >= 4 }
        return ParseResult(
            data = ScheduleJson.build(school, term, courses, periods = periodList,
                rawTermCode = TimetableText.selectedOption(html, "xnxq01id")?.takeIf { it.matches(Regex("[0-9]{4}-[0-9]{4}-[A-Za-z0-9_-]{1,24}")) }),
            warnings = warnings,
            stats = mapOf(
                "跳过" to skippedBlocks.toString(), "跳过原因" to "格子格式无效×$skippedBlocks",
                "表格行" to rows.size.toString(),
                "课表格子" to kbcontentCount.toString(),
                "课程数" to courses.size.toString(),
                "节次时间" to (periodList?.size?.toString() ?: "无"),
            ),
        )
    }

    private fun parseBlock(block: String, day: Int, rowSections: Pair<Int, Int>): List<RawCourse> {
        if (TimetableText.stripTags(block).isBlank()) return emptyList()
        val fonts = Regex("<font[^>]*title=[\"']([^\"']+)[\"'][^>]*>(.*?)</font>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(block).associate { it.groupValues[1] to TimetableText.stripTags(it.groupValues[2]).replace('\n', ' ') }
        val lines = TimetableText.stripTags(block).lines()
        val name = TimetableText.stripTags(block.split(Regex("(?i)<br\\s*/?>|<font")).first()).ifEmpty { lines.first() }
        val teacher = fonts.entries.firstOrNull { it.key.contains("老师") || it.key.contains("教师") }?.value
            ?: lines.getOrNull(1).orEmpty()
        val weekRaw = fonts.entries.firstOrNull { it.key.contains("周次") }?.value
            ?: lines.firstOrNull { it.contains("周") }.orEmpty()
        val room = fonts.entries.firstOrNull { it.key.contains("教室") || it.key.contains("地点") }?.value
            ?: lines.drop(1).lastOrNull { !it.contains("周") && it != teacher }.orEmpty()
        val bracket = Regex("\\[([^\\]]*节)\\]").find(weekRaw)?.groupValues?.get(1)
        val ranges = TimetableText.sectionRanges(bracket).ifEmpty { listOf(rowSections) }
        val weeksText = weekRaw.replace(Regex("\\[[^\\]]*\\]"), "").trim()
        return ranges.map { sections -> RawCourse(
            name = name.lines().first().trim(),
            teacher = teacher.trim(),
            room = room.trim(),
            day = day,
            startSection = sections.first,
            endSection = sections.second,
            weeks = TimetableText.parseWeeks(weeksText),
            weeksText = weeksText,
        ) }
    }
}

// ---------------------------------------------------------------- 开学日期

/** 学校没给开学日期时，让同学说“今天是第几周”，倒推第 1 周的周一 */
object TermStart {
    fun mondayFor(today: LocalDate, week: Int): LocalDate =
        today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).minusWeeks((week - 1).toLong())

    fun weekOf(start: LocalDate, today: LocalDate): Int =
        Math.floorDiv(java.time.temporal.ChronoUnit.DAYS.between(
            start.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)), today,
        ), 7L).toInt() + 1

    /** 粗略猜一个周次当默认值：秋季约 9 月第一周开学，春季约 2 月底，夏季约 7 月初 */
    fun guessWeek(data: JSONObject, today: LocalDate): Int {
        data.optJSONObject("calendar")?.optString("start")?.takeIf { it.isNotEmpty() }?.let { s ->
            runCatching { return weekOf(LocalDate.parse(s), today).coerceIn(1, 30) }
        }
        val term = data.optJSONObject("term")
        val year = term?.optString("xnm")?.toIntOrNull() ?: today.year
        val start = when (term?.optString("xqm")) {
            "12" -> LocalDate.of(year + 1, 2, 24)
            "16" -> LocalDate.of(year + 1, 7, 1)
            else -> LocalDate.of(year, 9, 1)
        }
        return weekOf(start, today).coerceIn(1, 30)
    }

    fun maxWeek(data: JSONObject): Int {
        val courses = data.optJSONArray("courses") ?: return 16
        var max = 0
        for (i in 0 until courses.length()) {
            val w = courses.optJSONObject(i)?.optJSONArray("weeks") ?: continue
            for (j in 0 until w.length()) max = maxOf(max, w.optInt(j))
        }
        return max.coerceAtLeast(16)
    }

    /** 按“今天是第 week 周”写入 calendar；已有的结束日期按最大周次重算 */
    fun apply(data: JSONObject, today: LocalDate, week: Int): JSONObject {
        val start = mondayFor(today, week.coerceIn(1, 30))
        val end = start.plusWeeks(maxWeek(data).toLong()).minusDays(1)
        return data.put("calendar", JSONObject().put("start", start.toString()).put("end", end.toString()))
    }
}

// ---------------------------------------------------------------- 新 URP

object UrpParser {
    private val bits = Regex("[01]{1,60}")
    private val digits = Regex("[0-9]{1,2}")
    private val containers = listOf("dateList", "selectCourseList", "xkxx", "data", "result")

    // JSONObject.NULL、嵌套对象和数组不能通过 optString 混入课程字段。
    private fun scalar(v: Any?): String = when (v) {
        is String -> v.trim()
        is Number -> v.toString().removeSuffix(".0")
        else -> ""
    }

    private fun teachers(value: Any?): String = if (value is JSONArray) {
        (0 until value.length()).map { scalar(value.opt(it)) }.filter { it.isNotEmpty() }.joinToString("、")
    } else scalar(value)

    private fun meeting(course: JSONObject, slot: JSONObject): RawCourse? {
        fun get(key: String) = scalar(slot.opt(key)).ifEmpty { scalar(course.opt(key)) }
        fun number(key: String) = get(key).takeIf { digits.matches(it) }?.toInt() ?: 0
        val day = number("classDay")
        val start = number("classSessions")
        val count = number("continuingSession")
        val end = start + count - 1
        val pattern = get("classWeek")
        // 新 URP 位串第一位是第 1 周，不跳过第一个 0。
        val weeks = if (bits.matches(pattern)) {
            pattern.mapIndexedNotNull { index, c -> if (c == '1') index + 1 else null }
        } else TimetableText.parseWeeks(get("weekDescription"))
        val name = get("courseName")
        if (name.isEmpty() || weeks.isEmpty() || day !in 1..7 || start !in 1..30 || count < 1 || end > 30) return null
        val campus = get("campusName")
        val building = get("teachingBuildingName").removePrefix(campus).trim()
        val room = get("classroomName").removePrefix(campus).trim()
        val teacher = teachers(slot.opt("attendClassTeacher")).ifEmpty { teachers(slot.opt("teacher")) }
            .ifEmpty { teachers(course.opt("attendClassTeacher")) }.ifEmpty { teachers(course.opt("teacher")) }
        return RawCourse(
            name = name, day = day, startSection = start, endSection = end, weeks = weeks, campus = campus,
            code = get("courseNumber").ifEmpty { get("courseCode") }.ifEmpty { get("courseNo") },
            credit = get("unit"), room = if (room.startsWith(building)) room else building + room,
            teacher = teacher.split(',', '，', '、', ';', '；').map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("、"),
        )
    }

    fun parse(school: School, text: String, today: LocalDate = LocalDate.now(top.nyqking.kb.SCHOOL_ZONE)): ParseResult {
        val root = try {
            val json = text.removePrefix("\uFEFF").trim()
            if (json.startsWith('[')) JSONArray(json) else JSONObject(json)
        } catch (_: org.json.JSONException) {
            throw ParseException("未读到新 URP 课表 JSON，请核对文件或重新打开本学期课表。", "NOT_JSON")
        }
        val courses = mutableListOf<RawCourse>()
        var skipped = 0
        var emptyArray = false
        fun visit(node: Any?, depth: Int) {
            if (depth > 8 || node == null || node == JSONObject.NULL) { skipped++; return }
            when (node) {
                is JSONArray -> {
                    if (node.length() == 0) emptyArray = true
                    for (i in 0 until node.length()) visit(node.opt(i), depth + 1)
                }
                is JSONObject -> {
                    if (node.has("timeAndPlaceList") || node.has("courseName")) {
                        val slots = node.optJSONArray("timeAndPlaceList")
                        if (slots != null && slots.length() > 0) {
                            for (i in 0 until slots.length()) {
                                val c = slots.optJSONObject(i)?.let { meeting(node, it) }
                                if (c == null) skipped++ else courses += c
                            }
                        } else {
                            val c = if (node.has("classDay")) meeting(node, node) else null
                            if (c == null) skipped++ else courses += c
                        }
                    } else for (key in containers) {
                        val child = node.opt(key)
                        if (child is JSONArray || child is JSONObject) visit(child, depth + 1)
                    }
                }
                else -> skipped++
            }
        }
        visit(root, 0)
        val warnings = mutableListOf<String>()
        if (skipped > 0) warnings += "已跳过 $skipped 条缺少排课信息或星期、节次、周次无效的记录。"
        val code = scalar((root as? JSONObject)?.opt("semester")).takeIf { it.matches(Regex("20[0-9]{2}-20[0-9]{2}-[123]")) }
        val term = if (code != null) TermGuess(code.take(4).toInt(), code.last().digitToInt()) else Terms.byDate(today).also {
            warnings += "学期按日期推测，请核对当前教学周。"
        }
        val counts = mapOf("跳过" to skipped.toString(), "跳过原因" to "排课信息缺失或无效×$skipped")
        if (courses.isEmpty() && skipped == 0 && emptyArray) {
            throw ParseException("所选学期没有排课记录，请切换学期。", "EMPTY_TERM_SCHEDULE", counts)
        }
        if (courses.isEmpty()) throw ParseException("没有可用的排课记录，请核对学期或课表格式。", "EMPTY", counts)
        val data = ScheduleJson.build(school, term, courses, rawTermCode = code)
        return ParseResult(data, warnings, counts + mapOf("课程数" to data.getJSONArray("courses").length().toString()))
    }
}
