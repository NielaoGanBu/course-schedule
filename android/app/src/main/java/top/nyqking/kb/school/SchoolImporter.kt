package top.nyqking.kb.school

import android.content.Context
import org.json.JSONArray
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

    fun auto(ctx: Context, school0: School, userAgent: String, session: WebSession, useHttp: Boolean): ParseResult {
        val http = CookieHttp(ctx, userAgent, session)
        // 有的学校（如上大）登录后跳到 http 页面；页面停在 http 上时，接口也用 http，免得登录状态对不上
        val school = if (useHttp && school0.host == "jwxt.shu.edu.cn" &&
            school0.base.startsWith("https://", ignoreCase = true)
        ) school0.copy(base = "http://" + school0.base.substring(8)) else school0
        Diagnostics.info(ctx, "开始读取", "自动读取课表", mapOf("学校" to school.name, "系统" to school.system.label, "教务地址" to DiagRedact.site(school.base)))
        val result = when (school.system) {
            EduSystem.ZHENGFANG -> zhengfang(ctx, http, school)
            EduSystem.EAMS -> eams(ctx, http, school)
            EduSystem.QIANGZHI -> qiangzhi(ctx, http, school)
            EduSystem.URP -> urp(http, school)
            // 西浦要先从当前页面里找个人课表编号，界面上走 xjtlu()，不会到这里
            EduSystem.TIMETABLEPLUS -> throw NotLoggedInException(XJTLU_OPEN_TIMETABLE)
            EduSystem.USST_SERVER, EduSystem.LOCAL -> error("该入口不使用网页登录")
        }
        logResult(ctx, result)
        return result
    }

    private fun logResult(ctx: Context, r: ParseResult) {
        val details = LinkedHashMap(r.stats)
        r.data.optJSONObject("term")?.let { details["学期"] = "${it.optString("xnm")}/${it.optString("xqm")}" }
        Diagnostics.ok(ctx, "解析课表", "识别到 ${r.courseCount} 门次课程", details)
        r.warnings.forEach { Diagnostics.warn(ctx, "解析课表", it) }
    }

    private fun leftSchool(school: School, res: CookieHttp.Response): Boolean {
        val host = hostOf(res.url)
        return host != school.host ||
            Regex("(?i)login_slogin|/cas/|/authserver/|/login\\b|/sso/").containsMatchIn(res.url.substringBefore('?')) &&
            (res.body.contains("type=\"password\"") || res.body.contains("type='password'"))
    }

    private fun isJson(text: String) = text.trimStart().let { it.startsWith("{") || it.startsWith("[") }

    // ---------------------------------------------------------- 正方

    private fun zhengfang(ctx: Context, http: CookieHttp, school: School): ParseResult {
        val base = school.base
        val index = http.get("$base/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default", "打开课表查询页")
        if (leftSchool(school, index)) throw NotLoggedInException(NOT_LOGGED_IN)
        val fallback = Terms.byDate()
        val (xnm, xqm) = ZhengfangParser.selectedTerm(index.body)
            ?.also { Diagnostics.ok(ctx, "确定学期", "用课表页当前选中的学期", mapOf("学年" to it.first, "学期代码" to it.second)) }
            ?: (fallback.year.toString() to ZhengfangParser.rawCode(school, fallback)).also {
                Diagnostics.warn(ctx, "确定学期", "课表页里没找到学期选择，按日期推测", mapOf("学年" to it.first, "学期代码" to it.second))
            }
        val form = mapOf("xnm" to xnm, "xqm" to xqm, "kzlx" to "ck", "xsdm" to "")
        val referer = "$base/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"
        var kb = http.post("$base/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151", "读取课表接口", form, referer)
        if (!isJson(kb.body)) {
            if (leftSchool(school, kb)) throw NotLoggedInException(NOT_LOGGED_IN)
            kb = http.post("$base/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151", "读取课表接口（备用）", form, referer)
        }
        val xqh = runCatching {
            val list = JSONObject(kb.body).optJSONArray("kbList") ?: JSONArray()
            (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("xqh_id")?.takeIf { s -> s.isNotEmpty() } }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        }.getOrNull() ?: "1"
        val rjc = runCatching {
            http.post("$base/kbcx/xskbcx_cxRjc.html?gnmkdm=N2151", "读取节次时间", mapOf("xnm" to xnm, "xqm" to xqm, "xqh_id" to xqh), referer).body
        }.getOrNull()
        val five = runCatching {
            http.get("$base/xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index", "读取校历", ajax = true).body
        }.getOrNull()
        return ZhengfangParser.parse(school, kb.body, xnm, xqm, rjc?.takeIf { isJson(it) }, five)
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

    private fun eams(ctx: Context, http: CookieHttp, school: School): ParseResult {
        val base = school.base
        val page = eamsGet(ctx, http, "$base/courseTableForStd.action", "打开我的课表页")
        if (leftSchool(school, page)) throw NotLoggedInException(NOT_LOGGED_IN)
        var ids = EamsParser.findIds(page.body)
        var pageText = page.body
        if (ids == null) {
            Thread.sleep(600)
            val idx = eamsGet(ctx, http, "$base/courseTableForStd!index.action", "打开我的课表页（备用）")
            ids = EamsParser.findIds(idx.body)
            pageText += idx.body
        }
        if (ids == null) {
            Diagnostics.fail(ctx, "找学生编号", "课表页里没找到学生编号（ids）")
            throw ParseException("课表页的格式和预期不一样。请在页面里手动打开「我的课表」，再点「读取当前页面」。", "NO_IDS")
        }
        val semesterCookie = http.cookie(base)
            ?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("semester.id=") }?.substringAfter('=')
        val semesterId = EamsParser.findSemesterId(pageText, semesterCookie)
        Diagnostics.info(ctx, "找学期", if (semesterId != null) "找到当前学期编号" else "没找到学期编号，交给教务用默认学期")
        var term: TermGuess? = null
        if (semesterId != null) {
            Thread.sleep(600)
            term = runCatching {
                val r = eamsGet(ctx, http, "$base/dataQuery.action", "读取学期列表", mapOf("dataType" to "semesterCalendar", "value" to semesterId, "empty" to "false"))
                EamsParser.parseSemesters(r.body)[semesterId]
            }.getOrNull()
        }
        term = term ?: EamsParser.termFromText(pageText)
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
        if (leftSchool(school, table)) throw NotLoggedInException(NOT_LOGGED_IN)
        return EamsParser.parse(school, table.body, term, semesterId)
    }

    // ---------------------------------------------------------- 强智

    private fun qiangzhi(ctx: Context, http: CookieHttp, school: School): ParseResult {
        val page = http.get("${school.base}/jsxsd/xskb/xskb_list.do", "打开学期理论课表")
        if (leftSchool(school, page) || (!page.body.contains("kbcontent") && page.body.contains("type=\"password\""))) {
            throw NotLoggedInException(NOT_LOGGED_IN)
        }
        val term = QiangzhiParser.selectedTerm(page.body)?.also { Diagnostics.ok(ctx, "确定学期", it.label) }
            ?: Terms.byDate().also { Diagnostics.warn(ctx, "确定学期", "没找到学期选择，按日期推测", mapOf("学期" to it.label)) }
        return QiangzhiParser.parse(school, page.body, term)
    }

    internal const val URP_PATH = "/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/curr/callback"

    private fun urp(http: CookieHttp, school: School): ParseResult {
        val response = http.get(school.base.trimEnd('/') + URP_PATH, "读取新 URP 本学期课表", ajax = true)
        if (leftSchool(school, response) || response.status in listOf(401, 403)) throw NotLoggedInException(NOT_LOGGED_IN)
        if (response.status !in 200..299 || !isJson(response.body)) {
            throw ParseException("未读到新 URP 课表，请确认已登录并打开本学期课表，或导入课表 JSON。", "URP_RESPONSE")
        }
        return UrpParser.parse(school, response.body)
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

    internal fun parsePage(school: School, evaluateResult: String?): ParseResult {
        val dump = runCatching {
            val json = JSONTokener(evaluateResult ?: "null").nextValue() as? String ?: error("empty")
            require(json.length <= 1_500_000)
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
        parsePage(school, evaluateResult).also { logResult(ctx, it) }

    fun xjtlu(ctx: Context, school: School, evaluateResult: String?, userAgent: String, session: WebSession): ParseResult {
        val hash = evaluateResult?.removeSurrounding("\"")?.takeIf { it.matches(Regex("[a-fA-F0-9]{64}")) }
            ?: throw NotLoggedInException(XJTLU_OPEN_TIMETABLE)
        Diagnostics.ok(ctx, "找个人课表", "找到个人课表编号（不记录、不保存）")
        val http = CookieHttp(ctx, userAgent, session)
        var res = http.get(XjtluParser.activityUrl(hash, withRange = true), "读取西浦课表接口", referer = "https://timetableplus.xjtlu.edu.cn/", ajax = true)
        if (res.status !in 200..299 || !XjtluParser.looksLikeTimetable(res.body)) {
            res = http.get(XjtluParser.activityUrl(hash, withRange = false), "读取西浦课表接口（不带周范围）", referer = "https://timetableplus.xjtlu.edu.cn/", ajax = true)
        }
        if (res.status in 400..499) {
            throw ParseException("个人课表链接打不开了（HTTP ${res.status}）。请在 e-Bridge 里刷新「My Personal Class Timetable」页面再试。", "XJTLU_HTTP_${res.status}")
        }
        if (res.status !in 200..299) {
            throw ParseException("西浦课表服务器暂时没响应（HTTP ${res.status}），请稍后再试。", "XJTLU_HTTP_${res.status}")
        }
        val result = XjtluParser.parse(school, res.body)
        logResult(ctx, result)
        return result
    }
}
