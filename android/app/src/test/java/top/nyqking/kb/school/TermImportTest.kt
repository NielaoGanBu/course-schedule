package top.nyqking.kb.school

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class TermImportTest {
    private val shu = checkNotNull(Schools.byId("shu"))
    private val html = """
        <select name=xnm><option value="">请选择</option><option value='2025'>2025-2026</option>
        <option selected="selected" value="2026">2026-2027</option></select>
        <select id="xqm"><option value=3>秋<option selected value=16>春<option value="32">夏</select>
        <select name="student"><option selected value="2026123456">张三</option></select>
    """.trimIndent()

    @Test fun emptyShuSpringThenManualFall() {
        val options = ZhengfangParser.options(html)
        assertEquals(listOf(TermOption("2025", "2025-2026"), TermOption("2026", "2026-2027", true)), options.years)
        assertEquals(listOf(TermOption("3", "秋"), TermOption("16", "春", true), TermOption("32", "夏")), options.terms)
        val web = WebSession()
        val error = assertThrows(EmptyTermSchedule::class.java) {
            SchoolImporter.queryZhengfang(shu, options, null) { _, form ->
                assertEquals("2026", form["xnm"])
                assertEquals("16", form["xqm"])
                web.whileOpen { """{"kbList":[],"sjkList":[],"xsxx":{"xm":"张三"}}""" }
            }
        }
        assertTrue(web.isOpen())
        assertEquals(options, error.options)
        assertEquals(TermOverride("2026", "16"), error.requested)
        assertEquals(TermOverride("2026", "3"), error.recommended)
        assertEquals(Diagnosis.EMPTY_TERM_SCHEDULE, Diagnosis.classify(error))
        assertEquals(error.recommended, error.retryTarget)
        val (target, json) = SchoolImporter.queryZhengfang(shu, options, error.retryTarget) { _, form ->
            assertEquals(mapOf("xnm" to "2026", "xqm" to "3", "kzlx" to "ck", "xsdm" to ""), form)
            web.whileOpen { """{"kbList":[{"kcmc":"数学","xqj":"1","jcs":"1-2","zcd":"1-5周"},{"xqj":"8"},null]}""" }
        }
        val result = ZhengfangParser.parse(shu, json.toString(), target.yearCode, target.termCode)
        assertEquals(1, result.courseCount)
        assertEquals("2", result.stats["跳过"])
        assertTrue(result.stats["跳过原因"]!!.contains("星期无效×1"))
        assertEquals("3", result.data.getString("rawTermCode"))
        assertEquals(TermOverride("2025", "16"), options.recommend(shu, target))
        web.close {}
        assertFalse(web.isOpen())
    }

    @Test fun manualOverrideAndMissingListAreDistinct() {
        val term = TermOverride("2025", "32")
        val ex = assertThrows(ParseException::class.java) {
            SchoolImporter.queryZhengfang(shu, ZhengfangParser.options(html), term) { _, form ->
                assertEquals("2025", form["xnm"])
                assertEquals("32", form["xqm"])
                "{}"
            }
        }
        assertEquals("NO_KBLIST", ex.code)
        assertEquals(Diagnosis.PARSER_MISMATCH, Diagnosis.classify(ex))
        assertEquals(Diagnosis.LOGIN_EXPIRED, Diagnosis.classify(NotLoggedInException("ignored")))
        assertEquals(Diagnosis.NETWORK_OR_VPN, Diagnosis.classify(IOException()))
        assertEquals(Diagnosis.CLEARTEXT_BLOCKED, Diagnosis.classify(IOException("CLEARTEXT not permitted")))
        assertEquals(Diagnosis.UNKNOWN, Diagnosis.classify(IllegalStateException()))
        assertEquals("16", ZhengfangParser.rawCode(shu, TermGuess(2026, 2)))
        assertEquals("12", ZhengfangParser.rawCode(Schools.byId("zjgsu")!!, TermGuess(2026, 2)))
    }

    @Test fun otherSystemsKeepTheirOwnTermIdentifiers() {
        val page = """<select name="semester.id"><option value="236">秋</option><option selected value="240">春</option></select>
            <select id="xnxq01id"><option value="2026-2027-1">秋</option><option value="2026-2027-2" selected>春</option></select>"""
        assertEquals("240", TimetableText.selectedOption(page, "semester.id"))
        val calendar = EamsParser.parseSemesters("""[{"id":"240","schoolYear":"2026-2027","name":"春季学期"}]""")
        assertEquals(TermGuess(2026, 2), calendar["240"])
        val urp = Schools.byId("custom-urp")!!
        val empty = assertThrows(ParseException::class.java) { UrpParser.parse(urp, """{"data":{"selectCourseList":[]}}""") }
        assertEquals(Diagnosis.EMPTY_TERM_SCHEDULE, Diagnosis.classify(empty))
        val mismatch = assertThrows(ParseException::class.java) { UrpParser.parse(urp, """{"error":"invalid"}""") }
        assertEquals(Diagnosis.PARSER_MISMATCH, Diagnosis.classify(mismatch))
        val terms = TimetableText.options(page, "xnxq01id")
        assertEquals(TermGuess(2026, 2), combinedTerm(terms.last().code))
        assertEquals("2026-2027-1", TermOptions(terms = terms).recommend(Schools.byId("ecust")!!, TermOverride("", "2026-2027-2"))?.termCode)
    }

    @Test fun reportContainsSessionStructureOnly() {
        val id = "abcdefgh"
        val private = "张三 2026123456"
        val raw = """{"xsxx":{"xm":"$private"},"kbList":[{"kcmc":"SECRET","xqj":1,"studentName":"张三","token":"SECRET"}],
            "sjkList":[],"Cookie":"SECRET","Authorization":"SECRET","ticket":"ST-abc","JSESSIONID":"SECRET"}"""
        val fp = DiagRedact.fingerprint(raw, "application/json; charset=UTF-8")
        val url = "https://user:SECRET@jwxt.shu.edu.cn/jwglxt/kbcx/xskbcx_cxXsgrkb.html;jsessionid=SECRET?gnmkdm=SECRET&ticket=ST-abc"
        val steps = listOf(
            DiagEvent.safe(DiagEvent.Level.OK, "开始导入", "教务接口", DiagReport.context(shu, null), id),
            DiagEvent.safe(DiagEvent.Level.OK, "读取课表接口", "已返回", fp + mapOf("HTTP" to "200",
                "地址" to DiagRedact.url(url), "字节数" to "123456", "姓名" to "张三", "Authorization" to "Bearer SECRET"), id, 125),
            DiagEvent.safe(DiagEvent.Level.FAIL, "读取失败", Diagnosis.EMPTY_TERM_SCHEDULE.advice,
                mapOf("分类" to "EMPTY_TERM_SCHEDULE"), id, 151),
        )
        val report = DiagReport.render(steps + DiagEvent(0, DiagEvent.Level.INFO, "旧数据", "姓名：张三，密码：SECRET"))
        for (needle in listOf("上海大学", id, "125 ms", "HTTP = 200", "kbList.length = 1", "sjkList.length = 0",
            "kcmc:string", "xqj:number", "EMPTY_TERM_SCHEDULE", "gnmkdm=…", "字节数 = 123456")) {
            assertTrue("$needle missing in $report", report.contains(needle))
        }
        val output = report + steps.joinToString { it.toJson().toString() } +
            DiagRedact.option(TermOption("SECRET", "张三")) + DiagRedact.fingerprint(html) +
            DiagRedact.text("Authorization: Bearer SECRET") + DiagRedact.text("Cookie: a=SECRET; b=SECRET")
        for (needle in listOf("2026123456", "张三", "password", "SECRET", "studentName", "ST-abc", "JSESSIONID",
            "cookie", "ticket", "token", "Authorization")) assertFalse(needle, output.contains(needle, ignoreCase = true))
        val later = DiagEvent.safe(DiagEvent.Level.OK, "开始导入", "读取当前页面", session = "ijklmnop")
        assertFalse(DiagReport.summary(steps + later).contains("EMPTY_TERM_SCHEDULE"))
    }
}
