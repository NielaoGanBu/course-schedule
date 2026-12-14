package top.nyqking.kb.school

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TimetableParsersTest {
    private fun school(id: String) = Schools.byId(id)!!

    @Test
    fun weeksMatchServerRules() {
        assertEquals((1..8).toList() + (10..16).filter { it % 2 == 0 }, TimetableText.parseWeeks("1-8周,10-16周(双)"))
        assertEquals(listOf(1, 3, 5, 7), TimetableText.parseWeeks("1-8周(单)"))
        assertEquals(listOf(1, 3, 5), TimetableText.parseWeeks("1,3,5(周)"))
        assertEquals((2..16 step 2).toList(), TimetableText.parseWeeks("2-16(双周)"))
        assertEquals("1-8,10,12周", TimetableText.weeksText(listOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 12)))
        assertEquals(1 to 4, TimetableText.parseSections("01-02-03-04节"))
    }

    @Test
    fun termGuessByDate() {
        assertEquals(TermGuess(2026, 1), Terms.byDate(LocalDate.of(2026, 12, 13)))
        assertEquals(TermGuess(2026, 1), Terms.byDate(LocalDate.of(2027, 1, 10)))
        assertEquals(TermGuess(2026, 2), Terms.byDate(LocalDate.of(2027, 3, 1)))
        assertEquals("12", TermGuess(2026, 2).appCode)
    }

    @Test
    fun zhengfangShuUsesItsOwnTermCodes() {
        val index = """
            <select name="xnm" id="xnm"><option value="2025">2025-2026</option><option value="2026" selected="selected">2026-2027</option></select>
            <select id="xqm" name="xqm"><option value="3">秋</option><option selected value="16">春</option></select>
        """.trimIndent()
        assertEquals("2026" to "16", ZhengfangParser.selectedTerm(index))
        val kb = """{"xsxx":{"XM":"某某","XH":"20261234"},"kbList":[
            {"kcmc":"高等数学","xm":"张老师","cdmc":"A101","xqj":"1","jcs":"1-2","zcd":"1-16周","kch_id":"0100","xf":"4"},
            {"kcmc":"体育","xm":"李老师","cdmc":"操场","xqj":"3","jcs":"5-6","zcd":"1-8周,10-16周(双)"}],
            "sjkList":[{"sjkcgs":"军训 1-2周"}]}"""
        val rjc = """[{"jcmc":"1","qssj":"8:00","jssj":"8:45"},{"jcmc":"2","qssj":"08:55","jssj":"09:40"}]"""
        val five = "2026-2027学年2学期(2027-02-22至2027-07-02)"
        val r = ZhengfangParser.parse(school("shu"), kb, "2026", "16", rjc, five)
        val term = r.data.getJSONObject("term")
        assertEquals("2026", term.getString("xnm"))
        assertEquals("12", term.getString("xqm")) // 上大春季 16 → App 内部第 2 学期
        assertEquals(2, r.courseCount)
        assertEquals("2027-02-22", r.data.getJSONObject("calendar").getString("start"))
        assertEquals("08:00", r.data.getJSONArray("periods").getJSONObject(0).getString("start"))
        assertEquals("军训 1-2周", r.data.getJSONArray("extra").getString(0))
        // 个人信息不进结果
        assertFalse(r.data.toString().contains("20261234"))
        assertFalse(r.data.toString().contains("某某"))
    }

    @Test
    fun zjgsuUsesWebLoginAndReadsZhengfangCalendar() {
        val zjgsu = school("zjgsu")
        assertTrue(zjgsu.usesWebLogin)
        assertEquals(EduSystem.ZHENGFANG, zjgsu.system)
        assertEquals("https://jwxt.zjgsu.edu.cn/jwglxt", zjgsu.base)
        assertTrue(zjgsu.entryUrl.startsWith("${zjgsu.base}/xtgl/login_slogin.html"))
        assertEquals("12", ZhengfangParser.rawCode(zjgsu, TermGuess(2026, 2)))
        val kb = """{"kbList":[{"xh":"fixture-student","kcmc":"程序设计","jsxm":"陈老师",
            "xqmc":"下沙校区","xqj":"1","jc":"1-2节","zcd":"1–6周(单)、8周"}]}"""
        val html = """2026-2027学年1学期(2026-09-14至2027-01-15)
            <span>2026—2027学年</span>&nbsp;第二学期（2027-02-22 ～ 2027-07-02）"""
        val data = ZhengfangParser.parse(zjgsu, kb, "2026", "12", areaFiveHtml = html).data
        assertEquals("zjgsu", data.getString("school"))
        assertEquals("2027-02-22", data.getJSONObject("calendar").getString("start"))
        val course = data.getJSONArray("courses").getJSONObject(0)
        assertEquals("陈老师", course.getString("teacher"))
        assertEquals("下沙校区", course.getString("campus"))
        assertEquals("[1,3,5,8]", course.getJSONArray("weeks").toString())
        assertFalse(data.toString().contains("fixture-student"))
    }

    @Test
    fun zhengfangUsesFirstNonBlankTeacherAndSkipsJsonNull() {
        fun teacher(xm: Any? = null, jsxm: Any? = null): String {
            val row = JSONObject("""{"kcmc":"程序设计","xqj":"1","jcs":"1-2","zcd":"1周"}""")
                .put("xm", xm).put("jsxm", jsxm)
            val kb = """{"kbList":[$row]}"""
            return ZhengfangParser.parse(school("zjgsu"), kb, "2026", "12")
                .data.getJSONArray("courses").getJSONObject(0).getString("teacher")
        }
        // put(key, null) 表示缺失，JSONObject.NULL 才是显式的 JSON null。
        assertEquals("陈老师", teacher(jsxm = " 陈老师 "))
        assertEquals("陈老师", teacher(JSONObject.NULL, "陈老师"))
        assertEquals("陈老师", teacher("  ", "陈老师"))
        assertEquals("王老师", teacher(" 王老师 ", "陈老师"))
        assertEquals("", teacher(JSONObject.NULL, JSONObject.NULL))
        assertEquals("", teacher(JSONObject.NULL))
        assertEquals("", teacher())
    }

    @Test(expected = ParseException::class)
    fun zhengfangLoginPageIsNotSchedule() {
        ZhengfangParser.parse(school("shu"), "<html>统一身份认证</html>", "2026", "3")
    }

    private val eamsHtml = """
        <script language="JavaScript">
        var table0 = new CourseTable(2026,84);
        var unitCount = 12;
        var index=0;
        var activity=null;
        var teachers = [{id:1,name:"王老师",lab:false}];
        var actTeachers = [{id:1,name:"王老师",lab:false},{id:2,name:"赵老师",lab:false}];
        var assistant = _.filter(actTeachers, function(actTeacher) {return (_.where(teachers, {id:actTeacher.id,name:actTeacher.name,lab:actTeacher.lab}).length == 0) && (actTeacher.lab == true);});
        var assistantName = "";
        var actTeacherId = [];
        var actTeacherName = [];
        for (var i = 0; i < actTeachers.length; i++) {actTeacherId.push(actTeachers[i].id);actTeacherName.push(actTeachers[i].name);}
        activity = new TaskActivity(actTeacherId.join(','),actTeacherName.join(','),"4567(B1001.02)","大学英语(2)(B1001.02)","99","奉贤一教101","00111111111111111100000000000000000000000000000000000",null,null,assistantName,"","");
        index =0*unitCount+0;
        table0.activities[index][table0.activities[index].length]=activity;
        index =0*unitCount+1;
        table0.activities[index][table0.activities[index].length]=activity;
        index =2*unitCount+4;
        table0.activities[index][table0.activities[index].length]=activity;
        var actTeachers = [{id:3,name:"陈老师",lab:false}];
        activity = new TaskActivity(actTeacherId.join(','),actTeacherName.join(','),"77(C2.01)","线性代数, 双语(C2.01)","5","徐汇 东部 205","01010101010101010000000000000000000000000000000000000",null,null,assistantName,"","");
        index =4*unitCount+6;
        table0.activities[index][table0.activities[index].length]=activity;
        index =4*unitCount+7;
        table0.activities[index][table0.activities[index].length]=activity;
        index =4*unitCount+8;
        table0.activities[index][table0.activities[index].length]=activity;
        </script>
    """.trimIndent()

    @Test
    fun eamsTaskActivityScript() {
        val r = EamsParser.parse(school("shnu"), eamsHtml, TermGuess(2026, 1))
        assertEquals(3, r.courseCount)
        val courses = r.data.getJSONArray("courses")
        val first = courses.getJSONObject(0)
        assertEquals("大学英语(2)", first.getString("name"))
        assertEquals("B1001.02", first.getString("code"))
        assertEquals("王老师,赵老师", first.getString("teacher"))
        assertEquals(1, first.getInt("day"))
        assertEquals(1, first.getInt("startSection"))
        assertEquals(2, first.getInt("endSection"))
        assertEquals(2, first.getJSONArray("weeks").getInt(0))
        assertEquals(17, first.getJSONArray("weeks").let { it.getInt(it.length() - 1) })
        val linear = courses.getJSONObject(2)
        assertEquals("线性代数, 双语", linear.getString("name"))
        assertEquals("陈老师", linear.getString("teacher"))
        assertEquals(5, linear.getInt("day"))
        assertEquals(7 to 9, linear.getInt("startSection") to linear.getInt("endSection"))
        assertEquals(listOf(1, 3, 5, 7, 9, 11, 13, 15), (0 until linear.getJSONArray("weeks").length()).map { linear.getJSONArray("weeks").getInt(it) })
        assertEquals("3", r.data.getJSONObject("term").getString("xqm"))
    }

    @Test
    fun eamsIdsSemesterAndTermNames() {
        val page = """bg.form.addInput(form,"ids","123456");
            <input type="hidden" name="semester.id" value="241"/>"""
        assertEquals("123456", EamsParser.findIds(page))
        assertEquals("241", EamsParser.findSemesterId(page))
        assertEquals("9", EamsParser.findSemesterId("nothing", cookieValue = "9"))
        val sem = EamsParser.parseSemesters("""{yearDom:"",semesters:{y0:[{id:240,schoolYear:"2025-2026",name:"2"},{id:241,schoolYear:"2026-2027",name:"1"}]}}""")
        assertEquals(TermGuess(2026, 1), sem["241"])
        assertEquals(TermGuess(2025, 2), sem["240"])
        assertEquals(TermGuess(2026, 2), EamsParser.termFromText("2026-2027学年第二学期 课表"))
    }

    @Test
    fun eamsLiveObjects() {
        val live = JSONObject("""{"unitCount":13,"cells":[
            {"i":14,"acts":[{"courseName":"物理(P1.01)","teacherName":"周老师","roomName":"B201","vaildWeeks":"0111100000000000000000"}]},
            {"i":15,"acts":[{"courseName":"物理(P1.01)","teacherName":"周老师","roomName":"B201","vaildWeeks":"0111100000000000000000"}]}]}""")
        val r = EamsParser.parseLive(school("shmtu"), live, TermGuess(2026, 1))
        val c = r.data.getJSONArray("courses").getJSONObject(0)
        assertEquals(2, c.getInt("day"))
        assertEquals(2 to 3, c.getInt("startSection") to c.getInt("endSection"))
        assertEquals("1-4周", c.getString("weeksText"))
    }

    @Test
    fun eamsPeriodsOnlyWhenTheyLineUp() {
        val ok = (0 until 4).joinToString("") { "<td>第${it + 1}节<br>${8 + it}:00-${8 + it}:45</td>" }
        assertEquals(4, EamsParser.periodsFromHtml(ok, 4)?.size)
        assertNull(EamsParser.periodsFromHtml(ok, 12))
    }

    private val qzHtml = """
        <select id="xnxq01id" name="xnxq01id"><option value="2025-2026-2">2025-2026-2</option><option selected="selected" value="2026-2027-1">2026-2027-1</option></select>
        <table id="kbtable" border="1">
        <tr><th>&nbsp;</th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th><th>星期六</th><th>星期日</th></tr>
        <tr><th>第一大节<br>(01,02小节)<br>08:00-09:40</th>
          <td><div id="a-1-2" class="kbcontent1">高数</div><div id="a-1" class="kbcontent" >高等数学A<br><font title='老师'>张三</font><br><font title='周次(节次)'>1-16(周)[01-02节]</font><br><font title='教室'>一教101</font><br>---------------------<br>形势与政策<br><font title='老师'>李四</font><br><font title='周次(节次)'>9-12(周)[01-02节]</font><br><font title='教室'>二教202</font><br></div></td>
          <td><div class="kbcontent">&nbsp;</div></td><td></td><td></td><td></td><td></td><td></td></tr>
        <tr><th>第二大节<br>(03,04小节)<br>10:00-11:40</th>
          <td></td><td></td><td><div class="kbcontent">大学物理<br><font title='老师'>王五</font><br><font title='周次(节次)'>2-16(双周)</font><br><font title='教室'>实验楼3</font><br></div></td><td></td><td></td><td></td><td></td></tr>
        </table>
    """.trimIndent()

    @Test
    fun qiangzhiKbcontent() {
        assertEquals(TermGuess(2026, 1), QiangzhiParser.selectedTerm(qzHtml))
        val r = QiangzhiParser.parse(school("ecust"), qzHtml, TermGuess(2026, 1))
        assertEquals(3, r.courseCount)
        val courses = r.data.getJSONArray("courses")
        val math = (0 until courses.length()).map { courses.getJSONObject(it) }.first { it.getString("name") == "高等数学A" }
        assertEquals("高等数学A", math.getString("name"))
        assertEquals("张三", math.getString("teacher"))
        assertEquals("一教101", math.getString("room"))
        assertEquals(1, math.getInt("day"))
        assertEquals(16, math.getJSONArray("weeks").length())
        val phys = (0 until courses.length()).map { courses.getJSONObject(it) }.first { it.getString("name") == "大学物理" }
        assertEquals(3, phys.getInt("day"))
        assertEquals(3 to 4, phys.getInt("startSection") to phys.getInt("endSection"))
        assertEquals(8, phys.getJSONArray("weeks").length())
        assertNotNull(r.data.optJSONArray("periods"))
    }

    @Test
    fun customSchoolBases() {
        val zf = Schools.custom(school("custom-zf"), "jw.example.edu.cn/jwglxt/xtgl/login_slogin.html")!!
        assertEquals("https://jw.example.edu.cn/jwglxt", zf.base)
        val eams = Schools.custom(school("custom-eams"), "https://jw.example.edu.cn/eams/home.action")!!
        assertEquals("https://jw.example.edu.cn/eams", eams.base)
        assertNull(Schools.custom(school("custom-qz"), "not a url"))
        assertTrue(Schools.all.count { it.id == Schools.USST } == 1)
    }

    @Test fun importsAreIndependentAndKeepGapsAndRawTerms() {
        val kb = """{"kbList":[{"kcmc":"物理","xqj":"1","jcs":"1-2,5-6","zcd":"1-8周(双)"}]}"""
        fun parse() = ZhengfangParser.parse(school("shu"), kb, "2026", "32").data
        val one = parse()
        assertFalse(one.getString("scheduleId") == parse().getString("scheduleId"))
        assertEquals("32", one.getString("rawTermCode"))
        val courses = one.getJSONArray("courses")
        assertEquals(2, courses.length())
        assertEquals(2, courses.getJSONObject(0).getInt("endSection"))
        assertEquals(5, courses.getJSONObject(1).getInt("startSection"))
        assertEquals("[2,4,6,8]", courses.getJSONObject(1).getJSONArray("weeks").toString())
        assertEquals("2026-2027-1", QiangzhiParser.parse(school("ecust"), qzHtml, TermGuess(2026, 1)).data.getString("rawTermCode"))
    }

    @Test fun pageReaderOnlyAcceptsStructuredScheduleFields() {
        val raw = """{"frames":[{"url":"https://example.com/?password=secret","html":"<input type=password>"}]}"""
        val error = org.junit.Assert.assertThrows(ParseException::class.java) {
            SchoolImporter.parsePage(school("shnu"), JSONObject.quote(raw))
        }
        assertEquals("NO_TABLE", error.code)
        assertFalse(error.message.orEmpty().contains("secret"))
        val live = """{"semesterId":"245","termText":"2026-2027学年第一学期","live":{"unitCount":12,
            "cells":[{"i":2,"acts":[{"courseName":"数学","vaildWeeks":"01111110000","token":"secret"}]}]}}"""
        val data = SchoolImporter.parsePage(school("shnu"), JSONObject.quote(live)).data
        assertEquals("245", data.getString("rawTermCode"))
        assertFalse(data.toString().contains("secret"))
    }

    @Test fun closedWebSessionRejectsLateHttpWrites() {
        val session = WebSession()
        var cleanups = 0
        session.whileOpen { assertTrue(session.isOpen()) }
        session.close { cleanups++ }
        session.close { cleanups++ }
        assertEquals(1, cleanups)
        assertFalse(session.isOpen())
        org.junit.Assert.assertThrows(java.util.concurrent.CancellationException::class.java) {
            session.whileOpen { error("late cookie write") }
        }
    }
}

class TermStartTest {
    @Test
    fun weekFromTodayRoundTrips() {
        val today = LocalDate.of(2026, 12, 13) // 周日
        val data = JSONObject().put("term", JSONObject().put("xnm", "2026").put("xqm", "3"))
            .put("courses", org.json.JSONArray().put(JSONObject().put("weeks", org.json.JSONArray(listOf(1, 18)))))
        TermStart.apply(data, today, 15)
        val start = LocalDate.parse(data.getJSONObject("calendar").getString("start"))
        assertEquals(java.time.DayOfWeek.MONDAY, start.dayOfWeek)
        assertEquals(15, TermStart.weekOf(start, today))
        assertEquals(15, TermStart.guessWeek(data, today))
        assertEquals(start.plusWeeks(18).minusDays(1).toString(), data.getJSONObject("calendar").getString("end"))
    }
}
