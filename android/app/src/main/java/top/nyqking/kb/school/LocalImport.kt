package top.nyqking.kb.school

import org.json.JSONObject
import top.nyqking.kb.SCHOOL_ZONE
import java.io.InputStream
import java.nio.ByteBuffer
import java.time.LocalDate

/** 文件只作为文本解析，原始文件、路径及异常文本不写入课表或诊断。 */
object LocalImport {
    const val MAX_BYTES = 2 * 1024 * 1024
    private fun bad(message: String): Nothing = throw ParseException(message, "LOCAL_FORMAT")

    fun readUtf8(input: InputStream): String {
        val buffer = ByteArray(MAX_BYTES + 1)
        var offset = 0
        while (offset < buffer.size) {
            val count = input.read(buffer, offset, buffer.size - offset)
            if (count < 0) break
            offset += count
        }
        if (offset > MAX_BYTES) bad("文件过大，请选择 2 MB 以内的文件。")
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(buffer, 0, offset)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) {
            bad("请先将文件另存为 UTF-8 编码。")
        }
    }

    private fun csvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var closed = false
        var i = 0
        while (i <= text.length) {
            val c = text.getOrNull(i) ?: '\n'
            when {
                quoted -> when {
                    c != '"' -> field.append(c)
                    text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                    else -> { quoted = false; closed = true }
                }
                c == ',' || c == '\n' || c == '\r' -> {
                    row.add(field.toString().trim())
                    if (row.size > 64 || rows.size > 2000) bad("CSV 最多支持 2000 条记录、64 列。")
                    field.clear()
                    closed = false
                    if (c != ',') {
                        if (row.any { it.isNotEmpty() }) rows.add(row)
                        row = mutableListOf()
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                    }
                }
                c == '"' && field.isEmpty() && !closed -> quoted = true
                closed || c == '"' -> bad("CSV 引号格式有误，字段内的双引号请写两次。")
                else -> field.append(c)
            }
            i++
        }
        if (quoted) bad("CSV 中的引号没有闭合。")
        return rows
    }

    private val aliases = mapOf(
        "name" to listOf("课程名", "课程名称", "课程", "course", "coursename", "name"),
        "day" to listOf("星期", "星期几", "day", "weekday"),
        "start" to listOf("开始节次", "起始节次", "开始节", "start", "startsection"),
        "end" to listOf("结束节次", "结束节", "end", "endsection"),
        "weeks" to listOf("周次", "上课周次", "weeks", "week"),
        "room" to listOf("教室", "上课地点", "地点", "room", "classroom"),
        "teacher" to listOf("教师", "老师", "任课教师", "teacher"),
        "campus" to listOf("校区", "campus"),
        "note" to listOf("备注", "note", "notes", "remark"),
    )
    private val weekdays = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    private val weekPart = Regex("""(?:第\s*)?\d{1,2}(?:\s*[-–—~至]\s*\d{1,2})?\s*周?\s*(?:[（(]?[单双]周?[）)]?)?""")

    private fun fromRows(school: School, rows: List<List<String>>, today: LocalDate): ParseResult {
        val header = rows.firstOrNull().orEmpty().map { it.lowercase().replace(Regex("[\\s_-]"), "") }
        val cols = aliases.mapValues { (_, names) -> header.indexOfFirst { it in names } }
        if (listOf("name", "day", "start", "end", "weeks").any { cols.getValue(it) < 0 }) {
            bad("需要课程名、星期、开始节次、结束节次和周次五个表头，请参照模板。")
        }
        val courses = rows.drop(1).mapIndexed { i, row ->
            fun get(key: String) = row.getOrNull(cols.getValue(key)).orEmpty()
            val weekday = get("day").replace(Regex("^(星期|周)"), "").replace("天", "日").lowercase()
            val day = when {
                weekday.matches(Regex("[1-7]")) -> weekday.toInt()
                weekday.matches(Regex("[一二三四五六日]")) -> "一二三四五六日".indexOf(weekday) + 1
                else -> weekdays.indexOfFirst { it == weekday || it.take(3) == weekday } + 1
            }
            fun section(key: String) = get(key).takeIf { it.matches(Regex("[0-9]{1,2}")) }?.toInt() ?: 0
            val start = section("start")
            val end = section("end")
            val weeksText = get("weeks")
            val weeks = TimetableText.parseWeeks(weeksText)
            if (row.size != header.size || get("name").isBlank() || day == 0 || start !in 1..end || end > 30 ||
                weeks.isEmpty() || weeksText.split(',', '，', '、', ';', '；').any { !weekPart.matches(it.trim()) || TimetableText.parseWeeks(it).isEmpty() }
            ) bad("第 " + (i + 2) + " 条记录的列数、课程名、星期、节次或周次有误，请核对模板。")
            RawCourse(
                name = get("name"), day = day, startSection = start, endSection = end, weeks = weeks,
                weeksText = weeksText, room = get("room"), teacher = get("teacher"), campus = get("campus"), note = get("note"),
            )
        }
        val data = ScheduleJson.build(school, Terms.byDate(today), courses)
        return ParseResult(data, listOf("学期按日期推测，请核对当前教学周。"), mapOf("课程数" to courses.size.toString()))
    }

    // 只将脚本作为静态文本交给已有解析器，不在 WebView 中加载页面。
    private fun parseHtml(school: School, source: String, today: LocalDate): ParseResult {
        if (Regex("""(?i)<input\b[^>]*\btype\s*=\s*["']?password\b|<title\b[^>]*>[^<]*(?:登录|统一身份认证|sign in|log in|login)""").containsMatchIn(source)) {
            throw ParseException("这是登录页面，请登录后打开个人课表，再保存 HTML。", "LOGIN_PAGE")
        }
        val scripts = Regex("""(?is)<script\b[^>]*>(.*?)</script>""").findAll(source).map { it.groupValues[1] }.toList()
        val html = source.replace(Regex("""(?is)<(script|style|noscript|form-control)\b[^>]*>.*?</\1>|<!--.*?-->"""), "")
        val guess = Terms.byDate(today)
        for (script in scripts) {
            if (!script.contains("\"kbList\"")) continue
            val obj = runCatching { JSONObject(script.substring(script.indexOf('{'), script.lastIndexOf('}') + 1)) }.getOrNull() ?: continue
            val rows = obj.optJSONArray("kbList") ?: continue
            val year = obj.optString("xnm").ifEmpty { TimetableText.selectedOption(html, "xnm") ?: guess.year.toString() }
            val code = obj.optString("xqm").ifEmpty { TimetableText.selectedOption(html, "xqm") ?: ZhengfangParser.rawCode(school, guess) }
            if (!year.matches(Regex("20[0-9]{2}")) || !code.matches(Regex("[A-Za-z0-9_-]{1,24}"))) bad("学期格式无效。")
            return ZhengfangParser.parse(school, JSONObject().put("kbList", rows).toString(), year, code, obj.optJSONArray("rjc")?.toString(), html)
        }
        if (scripts.any { Regex("""new\s+TaskActivity\s*\(""").containsMatchIn(it) }) {
            val term = EamsParser.termFromText(TimetableText.stripTags(html)) ?: guess
            return EamsParser.parse(school, scripts.joinToString("\n") + "\n" + html, term)
        }
        for (table in Regex("""(?is)<table\b[^>]*>(.*?)</table>""").findAll(html)) {
            if (Regex("""(?i)class=["']kbcontent["']""").containsMatchIn(table.value)) {
                val term = QiangzhiParser.selectedTerm(html) ?: guess
                val selector = TimetableText.selectedOption(html, "xnxq01id")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
                val prefix = if (selector != null) """<select id="xnxq01id"><option selected value="$selector"></option></select>""" else ""
                return QiangzhiParser.parse(school, prefix + table.value, term)
            }
            val rows = Regex("""(?is)<tr\b[^>]*>(.*?)</tr>""").findAll(table.value).map { row ->
                Regex("""(?is)<t[hd]\b[^>]*>(.*?)</t[hd]>""").findAll(row.groupValues[1])
                    .map { TimetableText.stripTags(it.groupValues[1]) }.toList()
            }.toList()
            if (rows.firstOrNull()?.any { it.lowercase() in aliases.getValue("name") } == true) return fromRows(school, rows, today)
        }
        throw ParseException("未找到静态课程数据。如果网页需要联网加载课表，请改用 CSV。", "NO_TABLE")
    }

    fun parse(school: School, input: String, today: LocalDate = LocalDate.now(SCHOOL_ZONE)): ParseResult {
        if (school.id == Schools.USST) bad("请使用多校版的本地课表入口。")
        if (input.length > MAX_BYTES || input.toByteArray().size > MAX_BYTES) bad("文件过大，请选择 2 MB 以内的文件。")
        val text = input.removePrefix("\uFEFF").trim()
        if (text.isEmpty() || '\u0000' in text) bad("请选择非空的 UTF-8 文本文件。")
        if (text.startsWith('{') || text.startsWith('[')) {
            return UrpParser.parse(school, text, today).also { it.data.put("source", "JSON") }
        }
        val html = text.startsWith('<')
        val result = if (html) parseHtml(school, text, today) else fromRows(school, csvRows(text.replace("\r\n", "\n").replace('\r', '\n')), today)
        result.data.put("source", if (html) "HTML" else "CSV")
        return result
    }
}
