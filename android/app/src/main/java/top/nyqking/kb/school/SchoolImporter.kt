package top.nyqking.kb.school

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException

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

    fun auto(ctx: Context, school0: School, userAgent: String, currentUrl: String? = null): ParseResult {
        val http = CookieHttp(ctx, userAgent)
        // 有的学校（如上大）登录后跳到 http 页面；页面停在 http 上时，接口也用 http，免得登录状态对不上
        val school = if (currentUrl?.startsWith("http://", ignoreCase = true) == true && hostOf(currentUrl) == school0.host &&
            school0.base.startsWith("https://", ignoreCase = true)
        ) school0.copy(base = "http://" + school0.base.substring(8)) else school0
        Diagnostics.info(ctx, "开始读取", "自动读取课表", mapOf("学校" to school.name, "系统" to school.system.label, "教务地址" to DiagRedact.url(school.base)))
        val result = when (school.system) {
            EduSystem.ZHENGFANG -> zhengfang(ctx, http, school)
            EduSystem.EAMS -> eams(ctx, http, school)
            EduSystem.QIANGZHI -> qiangzhi(ctx, http, school)
            // 西浦要先从当前页面里找个人课表编号，界面上走 xjtlu()，不会到这里
            EduSystem.TIMETABLEPLUS -> throw NotLoggedInException(XJTLU_OPEN_TIMETABLE)
            EduSystem.USST_SERVER -> throw IllegalStateException("上理走服务器通道")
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
        val semesterCookie = android.webkit.CookieManager.getInstance().getCookie(base)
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
        return EamsParser.parse(school, table.body, term)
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

    // ---------------------------------------------------------- 读当前页面

    /** 在页面里执行，返回 { url, frames:[{url, html}], live, blocked } 的 JSON 字符串 */
    val DUMP_SCRIPT = """
        (function(){
          var out = {frames: [], live: null, blocked: 0};
          function ser(t, w) {
            var uc = (typeof w.unitCount === 'number') ? w.unitCount : (t.unitCounts ? Math.round(t.unitCounts / 7) : Math.round(t.activities.length / 7));
            var cells = [];
            for (var i = 0; i < t.activities.length; i++) {
              var a = t.activities[i]; if (!a || !a.length) continue;
              var acts = [];
              for (var j = 0; j < a.length; j++) { var x = a[j] || {};
                acts.push({courseName: String(x.courseName || ''), teacherName: String(x.teacherName || ''), roomName: String(x.roomName || ''), vaildWeeks: String(x.vaildWeeks || x.validWeeks || '')}); }
              cells.push({i: i, acts: acts});
            }
            return {unitCount: uc, cells: cells};
          }
          function walk(w, depth) {
            try {
              var d = w.document;
              out.frames.push({url: String(w.location.href), html: String(d.documentElement.outerHTML).slice(0, 1500000)});
              if (!out.live) { for (var k = 0; k < 6; k++) { var t = w['table' + k]; if (t && t.activities && t.activities.length) { out.live = ser(t, w); break; } } }
              for (var i = 0; i < w.frames.length && depth < 3; i++) walk(w.frames[i], depth + 1);
            } catch (e) { out.blocked++; }
          }
          walk(window, 0);
          return JSON.stringify(out);
        })()
    """.trimIndent()

    private fun readDump(ctx: Context, evaluateResult: String?): Pair<JSONObject, List<JSONObject>> {
        val dump = runCatching {
            val inner = JSONTokener(evaluateResult ?: "null").nextValue() as? String ?: throw IOException("页面没有返回内容")
            JSONObject(inner)
        }.getOrElse {
            Diagnostics.fail(ctx, "读取当前页面", "读不到页面内容：${it.message}")
            throw ParseException("读不到当前页面的内容，请等页面加载完再试。", "DUMP_FAILED")
        }
        val frames = dump.optJSONArray("frames") ?: JSONArray()
        val htmls = (0 until frames.length()).mapNotNull { frames.optJSONObject(it) }
        Diagnostics.info(
            ctx, "读取当前页面", "拿到 ${htmls.size} 个页面框架",
            buildMap {
                put("跨域无法读取", dump.optInt("blocked").toString())
                put("页面对象", if (dump.optJSONObject("live") != null) "有课表对象" else "无")
                htmls.take(4).forEachIndexed { i, f ->
                    put("框架${i + 1}", DiagRedact.url(f.optString("url")) + " " + DiagRedact.fingerprint(f.optString("html")).entries.joinToString(" ") { "${it.key}:${it.value}" })
                }
            },
        )
        return dump to htmls
    }

    // ---------------------------------------------------------- 西浦 TimetablePlus

    /**
     * 西浦：从当前页面（e-Bridge 课表页里的 iframe 地址，或已经打开的 TimetablePlus 页面）找到个人课表编号，
     * 再请求 TimetablePlus 的接口。编号只存在这个函数的局部变量里，诊断里的地址都经过打码。
     * 会联网，要在 IO 线程调用。
     */
    fun xjtlu(ctx: Context, school: School, evaluateResult: String?, currentUrl: String?, userAgent: String): ParseResult {
        Diagnostics.info(ctx, "开始读取", "西浦课表", mapOf("学校" to school.name, "系统" to school.system.label, "当前页面" to DiagRedact.url(currentUrl)))
        val (_, frames) = readDump(ctx, evaluateResult)
        val sources = buildList {
            add(currentUrl)
            frames.forEach { add(it.optString("url")) }
            frames.forEach { add(it.optString("html")) }
        }
        val hash = XjtluParser.findHash(*sources.toTypedArray())
        if (hash == null) {
            Diagnostics.warn(
                ctx, "找个人课表", "当前页面里没找到 TimetablePlus 个人课表",
                mapOf("当前页面" to DiagRedact.url(currentUrl), "页面里提到 timetableplus" to sources.count { it?.contains("timetableplus", true) == true }.toString()),
            )
            throw NotLoggedInException(XJTLU_OPEN_TIMETABLE)
        }
        Diagnostics.ok(ctx, "找个人课表", "找到个人课表编号（不记录、不保存）")
        val http = CookieHttp(ctx, userAgent)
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

    fun fromPage(ctx: Context, school: School, evaluateResult: String?): ParseResult {
        val (dump, htmls) = readDump(ctx, evaluateResult)
        val allText = htmls.joinToString("\n") { it.optString("html") }
        val result = dump.optJSONObject("live")?.let { live ->
            EamsParser.parseLive(school, live, EamsParser.termFromText(allText) ?: Terms.byDate(), allText)
        } ?: when {
            allText.contains("TaskActivity") -> EamsParser.parse(school, htmls.first { it.optString("html").contains("TaskActivity") }.optString("html"), EamsParser.termFromText(allText) ?: Terms.byDate())
            allText.contains("kbcontent") -> {
                val html = htmls.first { it.optString("html").contains("kbcontent") }.optString("html")
                QiangzhiParser.parse(school, html, QiangzhiParser.selectedTerm(html) ?: Terms.byDate())
            }
            else -> {
                Diagnostics.fail(ctx, "读取当前页面", "页面里没有认得出的课表")
                throw ParseException("当前页面里没找到课表。请先在页面里打开「我的课表」或「学期理论课表」，等课表显示出来再点。", "NO_TABLE")
            }
        }
        logResult(ctx, result)
        return result
    }
}
