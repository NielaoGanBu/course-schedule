package top.nyqking.kb.school

import android.content.Context
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 同学在 WebView 里登录后，读课表的两条路：
 * - 自动：用 WebView 的会话直接请求教务的课表接口；
 * - 读当前页面：同学自己点开「我的课表」，App 读取页面内容（含页面脚本里的课表对象）。
 */
class NotLoggedInException(message: String) : Exception(message)

object SchoolImporter {
    const val XJTLU_OPEN_TIMETABLE =
        "还没找到你的个人课表。请先在页面里登录 e-Bridge，打开「My Personal Class Timetable」，等课表显示出来再点「读取课表」。"
    private const val NOT_LOGGED_IN = "还没有进入教务系统：请先在页面里完成登录，看到教务系统首页后再点「读取课表」。"

    fun auto(ctx: Context, school0: School, userAgent: String, session: WebSession, useHttp: Boolean, target: TermOverride? = null): ParseResult {
        val http = CookieHttp(ctx, userAgent, session)
        // 有的学校（如上大）登录后跳到 http 页面；页面停在 http 上时，接口也用 http，免得登录状态对不上
        val school = if (useHttp && school0.host == "jwxt.shu.edu.cn" &&
            school0.base.startsWith("https://", ignoreCase = true)
        ) school0.copy(base = "http://" + school0.base.substring(8)) else school0
        Diagnostics.ok(ctx, "开始读取", "已确定教务地址", mapOf("教务地址" to DiagRedact.url(school.base)))
        return when (school.system) {
            EduSystem.ZHENGFANG -> zhengfang(ctx, http, school, target)
            EduSystem.EAMS -> eams(ctx, http, school, target)
            EduSystem.QIANGZHI -> qiangzhi(ctx, http, school, target)
            EduSystem.URP -> urp(ctx, http, school, target)
            // 西浦要先从当前页面里找个人课表编号，界面上走 xjtlu()，不会到这里
            EduSystem.TIMETABLEPLUS -> throw NotLoggedInException(XJTLU_OPEN_TIMETABLE)
            EduSystem.USST_SERVER, EduSystem.LOCAL -> error("该入口不使用网页登录")
        }
    }

    private fun leftSchool(school: School, res: CookieHttp.Response): Boolean =
        res.status == 401 || res.status == 403 || hostOf(res.url) != school.host ||
            (!isJson(res.body) && (DiagRedact.loginPage(res.body) ||
                Regex("(?i)login_slogin|/cas/login|/authserver/login|/login\\b|/sso/login").containsMatchIn(res.url.substringBefore('?'))))

    private fun verify(school: School, response: CookieHttp.Response) {
        if (leftSchool(school, response)) throw NotLoggedInException(NOT_LOGGED_IN)
        if (response.status >= 500) throw java.io.IOException("HTTP ${response.status}")
        if (response.status !in 200..299) throw ParseException("教务接口未成功返回，请检查教务地址。", "HTTP_${response.status}")
    }

    private fun isJson(text: String) = text.trimStart().let { it.startsWith("{") || it.startsWith("[") }

    // ---------------------------------------------------------- 正方

    internal fun queryZhengfang(
        school: School, options: TermOptions, target: TermOverride?,
        post: (TermOverride, Map<String, String>) -> String,
    ): Pair<TermOverride, JSONObject> {
        val fallback = Terms.byDate()
        val term = target ?: options.selected() ?: TermOverride(
            options.years.firstOrNull { it.selected }?.code ?: fallback.year.toString(),
            options.terms.firstOrNull { it.selected }?.code ?: ZhengfangParser.rawCode(school, fallback),
        )
        val body = post(term, mapOf("xnm" to term.yearCode, "xqm" to term.termCode, "kzlx" to "ck", "xsdm" to ""))
        val raw = runCatching { JSONObject(body) }.getOrElse { throw ParseException("教务返回的不是课表数据。", "NOT_JSON") }
        val rows = raw.optJSONArray("kbList") ?: throw ParseException("课表数据缺少 kbList。", "NO_KBLIST")
        if (rows.length() == 0) throw EmptyTermSchedule(school, term, options)
        return term to raw
    }

    private fun zhengfang(ctx: Context, http: CookieHttp, school: School, target: TermOverride?): ParseResult {
        val base = school.base
        val referer = "$base/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"
        val index = http.get(referer, "打开课表查询页")
        verify(school, index)
        val options = ZhengfangParser.options(index.body)
        val (term, kb) = queryZhengfang(school, options, target) { selected, form ->
            Diagnostics.term(ctx, selected, options, selected.display(school))
            if (target == null && options.selected() == null) Diagnostics.warn(ctx, "确定学期", "页面没有完整的默认选择，按日期补全")
            var res = http.post("$base/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151", "读取课表接口", form, referer)
            if (!isJson(res.body) && !leftSchool(school, res)) {
                res = http.post("$base/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151", "读取课表接口（备用）", form, referer)
            }
            verify(school, res)
            res.body
        }
        val (xnm, xqm) = term
        val list = kb.getJSONArray("kbList")
        val xqh = (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("xqh_id")?.ifEmpty { null } }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "1"
        val rjc = runCatching {
            http.post("$base/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151", "读取节次时间", mapOf("xnm" to xnm, "xqm" to xqm, "xqh_id" to xqh), referer).body
        }.getOrNull()
        val five = runCatching {
            http.get("$base/xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index", "读取校历", ajax = true).body
        }.getOrNull()
        return ZhengfangParser.parse(school, kb.toString(), xnm, xqm, rjc?.takeIf { isJson(it) }, five)
    }

    // ---------------------------------------------------------- 树维

    private fun eamsGet(ctx: Context, http: CookieHttp, url: String, step: String, form: Map<String, String>? = null, referer: String? = null): CookieHttp.Response {
        repeat(2) { attempt ->
            val r = if (form == null) http.get(url, step, referer) else http.post(url, step, form, referer, ajax = false)
            // 树维点得太快会返回“请不要过快点击”，等一下再来
            if (!r.body.contains("过快") || attempt == 1) return r
            Diagnostics.warn(ctx, step, "教务提示点击过快，1.5 秒后重试")
            Thread.sleep(1500)
        }
        error("unreachable")
    }

    private fun eams(ctx: Context, http: CookieHttp, school: School, target: TermOverride?): ParseResult {
        val base = school.base
        val page = eamsGet(ctx, http, "$base/courseTableForStd.action", "打开我的课表页")
        verify(school, page)
        var ids = EamsParser.findIds(page.body)
        var pageText = page.body
        if (ids == null) {
            Thread.sleep(600)
            val idx = eamsGet(ctx, http, "$base/courseTableForStd!index.action", "打开我的课表页（备用）")
            verify(school, idx)
            ids = EamsParser.findIds(idx.body)
            pageText += idx.body
        }
        if (ids == null) {
            Diagnostics.fail(ctx, "找学生编号", "课表页里没找到学生编号（ids）")
            throw ParseException("课表页的格式和预期不一样。请在页面里手动打开「我的课表」，再点「读取当前页面」。", "NO_IDS")
        }
        val semesterCookie = http.cookie(base)
            ?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("semester.id=") }?.substringAfter('=')
        val pageOptions = TimetableText.options(pageText, "semester.id").filter { it.code.matches(Regex("""\d{1,12}""")) }
        val currentId = pageOptions.firstOrNull { it.selected }?.code ?: EamsParser.findSemesterId(pageText, semesterCookie)
        val semesterId = target?.termCode ?: currentId
        val calendar = if (semesterId != null) {
            Thread.sleep(600)
            runCatching {
                val r = eamsGet(ctx, http, "$base/dataQuery.action", "读取学期列表", mapOf("dataType" to "semesterCalendar", "value" to semesterId, "empty" to "false"))
                EamsParser.parseSemesters(r.body)
            }.getOrDefault(emptyMap())
        } else emptyMap()
        val options = TermOptions(terms = (calendar.map { TermOption(it.key, it.value.label, it.key == currentId) } + pageOptions).distinctBy { it.code })
        val requested = TermOverride("", semesterId.orEmpty())
        var term = calendar[semesterId] ?: pageOptions.firstOrNull { it.code == semesterId }?.let { EamsParser.termFromText(it.label) }
            ?: if (target == null) EamsParser.termFromText(pageText) else null
        Diagnostics.term(ctx, requested, options, term?.label)
        if (term == null) {
            term = Terms.byDate()
            Diagnostics.warn(ctx, "确定学期", "没读到学期名称，按日期推测", mapOf("学期" to term.label))
        } else {
            Diagnostics.ok(ctx, "确定学期", term.label)
        }
        Thread.sleep(600)
        val form = linkedMapOf("ignoreHead" to "1", "setting.kind" to "std", "startWeek" to "", "ids" to ids)
        semesterId?.let { form["semester.id"] = it }
        val table = eamsGet(ctx, http, "$base/courseTableForStd!courseTable.action", "读取课表", form, "$base/courseTableForStd.action")
        verify(school, table)
        if (!table.body.contains("TaskActivity") && Regex("new\\s+CourseTable|table0|暂无课程").containsMatchIn(table.body)) {
            throw EmptyTermSchedule(school, requested, options)
        }
        return EamsParser.parse(school, table.body, term, semesterId)
    }

    // ---------------------------------------------------------- 强智

    private fun qiangzhi(ctx: Context, http: CookieHttp, school: School, target: TermOverride?): ParseResult {
        val url = "${school.base}/jsxsd/xskb/xskb_list.do"
        val page = if (target == null) http.get(url, "打开学期理论课表")
        else http.post(url, "读取指定学期理论课表", mapOf("xnxq01id" to target.termCode), url, ajax = false)
        verify(school, page)
        val options = TermOptions(terms = TimetableText.options(page.body, "xnxq01id").filter { combinedTerm(it.code) != null })
        val selected = options.terms.firstOrNull { it.selected }?.code
        val requested = target ?: TermOverride("", selected.orEmpty())
        Diagnostics.term(ctx, requested, options, requested.display(school))
        if (selected != null && target != null && selected != target.termCode) {
            throw ParseException("学校仍返回默认学期，请在教务页面切换学期后读取当前页面。", "TERM_MISMATCH")
        }
        val term = combinedTerm(requested.termCode) ?: Terms.byDate()
        val blocks = Regex("""(?is)<div[^>]*class=["']kbcontent["'][^>]*>(.*?)</div>""").findAll(page.body)
        if (Regex("""(?i)kbtable|timetable|暂无课程""").containsMatchIn(page.body) &&
            blocks.none { TimetableText.stripTags(it.groupValues[1]).isNotBlank() }) {
            throw EmptyTermSchedule(school, requested, options)
        }
        return QiangzhiParser.parse(school, page.body, term).also {
            if (requested.termCode.isNotBlank()) it.data.put("rawTermCode", requested.termCode)
        }
    }

    internal const val URP_PATH = "/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/curr/callback"

    private fun urp(ctx: Context, http: CookieHttp, school: School, target: TermOverride?): ParseResult {
        val path = school.base.trimEnd('/') + URP_PATH
        val url = if (target == null) path else "$path?planCode=" + java.net.URLEncoder.encode(target.termCode, "UTF-8")
        Diagnostics.term(ctx, target ?: TermOverride("", "curr"), TermOptions())
        val response = http.get(url, "读取新 URP 本学期课表", ajax = true)
        verify(school, response)
        if (!isJson(response.body)) throw ParseException("未读到新 URP 课表，请确认已登录并打开本学期课表。", "URP_RESPONSE")
        return try {
            UrpParser.parse(school, response.body)
        } catch (e: ParseException) {
            if (e.code == "EMPTY_TERM_SCHEDULE") {
                throw EmptyTermSchedule(school, target ?: TermOverride("", "curr"), TermOptions())
            }
            throw e
        }
    }

    // ---------------------------------------------------------- 读当前页面

    /** 同一个本地采集器也供书签使用。Android 模式不会联网，只返回排课字段。 */
    fun pageScript(ctx: Context): String = ctx.assets.open("grab.js").bufferedReader().use {
        it.readText().replace("__KB_MODE__", "android")
    }

    // 只返回西浦课表接口必需的编号。不把地址、页面内容或编号写入诊断。
    val XJTLU_SCRIPT = """
        (function () {
          function find(w, depth) {
            try {
              var d = w.document;
              if (d.querySelector('input[type="password"]')) return null;
              var links = [w.location.href];
              d.querySelectorAll('iframe,frame,a').forEach(function (e) { links.push(e.src || e.href); });
              for (var link of links) {
                var url = new URL(link, w.location.href);
                if (url.hostname !== 'timetableplus.xjtlu.edu.cn') continue;
                var m = (url.pathname + url.hash).match(/^(?:\/pt\/?#\/|\/ptapi\/api\/enrollment\/hash\/)([a-f0-9]{64})(?![a-f0-9])/i);
                if (m) return m[1];
              }
              for (var i = 0; depth < 3 && i < w.frames.length; i++) {
                var result = find(w.frames[i], depth + 1);
                if (result) return result;
              }
            } catch (e) {}
            return null;
          }
          return find(window, 0);
        })()
    """.trimIndent()

    internal fun parsePage(school: School, evaluateResult: String?, fingerprint: (String) -> Unit = {}): ParseResult {
        val dump = runCatching {
            val json = JSONTokener(evaluateResult ?: "null").nextValue() as? String ?: error("empty")
            require(json.length <= 1_500_000)
            fingerprint(json)
            JSONObject(json)
        }.getOrElse { throw ParseException("读不到当前页面的课表，请等页面加载完再试。", "DUMP_FAILED") }
        if (school.system == EduSystem.URP && (dump.has("selectCourseList") || dump.has("dateList") || dump.has("xkxx"))) {
            return UrpParser.parse(school, dump.toString())
        }
        val live = dump.optJSONObject("live")
        if (live != null) {
            val times = dump.optJSONArray("times")?.join(" ").orEmpty()
            live.put("semesterId", dump.opt("semesterId"))
            return EamsParser.parseLive(school, live, EamsParser.termFromText(dump.optString("termText")) ?: Terms.byDate(), times)
        }
        val table = dump.optString("table")
        if (table.contains("kbcontent")) {
            return QiangzhiParser.parse(school, table, QiangzhiParser.selectedTerm(table) ?: Terms.byDate())
        }
        throw ParseException("当前页面里没找到课表。请先打开「我的课表」「学期理论课表」或新 URP 课表 JSON 页面。", "NO_TABLE")
    }

    fun fromPage(ctx: Context, school: School, evaluateResult: String?): ParseResult =
        parsePage(school, evaluateResult) { body ->
            Diagnostics.ok(ctx, "页面结构", "本机采集结果", DiagRedact.fingerprint(body))
        }

    fun xjtlu(ctx: Context, school: School, evaluateResult: String?, userAgent: String, session: WebSession): ParseResult {
        val hash = evaluateResult?.removeSurrounding("\"")?.takeIf { it.matches(Regex("[a-fA-F0-9]{64}")) }
            ?: throw NotLoggedInException(XJTLU_OPEN_TIMETABLE)
        Diagnostics.ok(ctx, "找个人课表", "找到个人课表编号（不记录、不保存）")
        val http = CookieHttp(ctx, userAgent, session)
        var res = http.get(XjtluParser.activityUrl(hash, withRange = true), "读取西浦课表接口", referer = "https://timetableplus.xjtlu.edu.cn/", ajax = true)
        if (res.status !in 200..299 || !XjtluParser.looksLikeTimetable(res.body)) {
            res = http.get(XjtluParser.activityUrl(hash, withRange = false), "读取西浦课表接口（不带周范围）", referer = "https://timetableplus.xjtlu.edu.cn/", ajax = true)
        }
        if (res.status == 401 || res.status == 403 || DiagRedact.loginPage(res.body)) throw NotLoggedInException(XJTLU_OPEN_TIMETABLE)
        if (res.status in 400..499) {
            throw ParseException("个人课表链接打不开了（HTTP ${res.status}）。请在 e-Bridge 里刷新「My Personal Class Timetable」页面再试。", "XJTLU_HTTP_${res.status}")
        }
        if (res.status !in 200..299) {
            throw ParseException("西浦课表服务器暂时没响应（HTTP ${res.status}），请稍后再试。", "XJTLU_HTTP_${res.status}")
        }
        return XjtluParser.parse(school, res.body)
    }
}
