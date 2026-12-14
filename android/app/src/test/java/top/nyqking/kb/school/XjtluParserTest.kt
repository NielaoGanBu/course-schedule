package top.nyqking.kb.school

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class XjtluParserTest {
    private val school = Schools.byId("xjtlu")!!
    private val hash = "a1b2c3d4e5f6".repeat(5) + "abcd"

    // 和 TimetablePlus 接口一样：顶层数组，时间是 UTC（01:00Z = 北京 9:00），0 = 周一，周次是教学周
    private val sample = """
        [
          {"moduleId":"MTH013","activityType":"Lecture","staff":"Alice Wang, Bob Li","location":"SIP-SA101",
           "weekPattern":"1-4, 6-13","scheduledDay":"0","startTime":"2000-01-01T01:00:00Z","endTime":"2000-01-01T02:50:00Z","identity":"x"},
          {"moduleId":"MTH013","activityType":"Tutorial","staff":"Bob Li","location":"TC-B201",
           "weekPattern":"2-13","scheduledDay":2,"startTime":"2000-01-01T06:00:00Z","endTime":"2000-01-01T06:50:00Z"},
          {"moduleId":"EAP011","activityType":"Seminar","staff":"","location":"FB223",
           "weekPattern":"5","scheduledDay":4,"startTime":"2000-01-01T11:30:00Z","endTime":"2000-01-01T12:50:00Z"},
          {"moduleId":"","activityType":"Lab","scheduledDay":1,"startTime":"bad","endTime":"bad"}
        ]
    """.trimIndent()

    @Test
    fun findsHashInIframeAndUrls() {
        val html = """<div><iframe src="https://timetableplus.xjtlu.edu.cn/pt/#/${hash.uppercase()}" width="100%"></iframe></div>"""
        assertEquals(hash, XjtluParser.findHash(null, "https://ebridge.xjtlu.edu.cn/urd/sits.urd/run/siw_lgn", html))
        assertEquals(hash, XjtluParser.findHash("https://timetableplus.xjtlu.edu.cn/pt/#/$hash"))
        assertEquals(hash, XjtluParser.findHash("""{"src":"https:\/\/timetableplus.xjtlu.edu.cn\/pt\/#\/$hash"}"""))
        assertNull(XjtluParser.findHash("https://ebridge.xjtlu.edu.cn/", "<html>no timetable</html>"))
        assertNull(XjtluParser.findHash("https://timetableplus.xjtlu.edu.cn/pt/#/${hash}ff"))
        assertTrue(XjtluParser.activityUrl(hash, true).endsWith("/hash/$hash/activity?start=1&end=20"))
    }

    @Test
    fun parsesHoursIntoSectionsAndTeachingWeeksIntoNaturalWeeks() {
        val r = XjtluParser.parse(school, sample, LocalDate.of(2026, 10, 20))
        val term = r.data.getJSONObject("term")
        assertEquals("2026", term.getString("xnm"))
        assertEquals("3", term.getString("xqm"))
        val cal = r.data.getJSONObject("calendar")
        assertEquals("2026-09-07", cal.getString("start"))
        assertEquals("2026-12-13", cal.getString("end"))

        val courses = r.data.getJSONArray("courses")
        assertEquals(3, courses.length())
        val lecture = courses.getJSONObject(0)
        assertEquals("MTH013 Lecture", lecture.getString("name"))
        assertEquals("MTH013", lecture.getString("code"))
        assertEquals(1, lecture.getInt("day"))
        assertEquals(1, lecture.getInt("startSection"))
        assertEquals(2, lecture.getInt("endSection"))
        assertEquals("SA101", lecture.getString("room"))
        assertEquals("独墅湖校区", lecture.getString("campus"))
        assertEquals("Alice Wang、Bob Li", lecture.getString("teacher"))
        // 教学周 1-4,6-13 → 自然周 1-3,5,7-14（第 4 自然周是国庆）
        assertEquals(listOf(1, 2, 3, 5, 7, 8, 9, 10, 11, 12, 13, 14), lecture.getJSONArray("weeks").toList())
        assertTrue(lecture.getString("weeksText").contains("西浦教学周"))

        val tutorial = courses.getJSONObject(1)
        assertEquals(3, tutorial.getInt("day"))
        assertEquals(6, tutorial.getInt("startSection")) // 14:00
        assertEquals(6, tutorial.getInt("endSection"))
        assertEquals("太仓校区", tutorial.getString("campus"))

        val seminar = courses.getJSONObject(2)
        assertEquals(5, seminar.getInt("day"))
        assertEquals(11, seminar.getInt("startSection")) // 19:30 → 19 点那节
        assertEquals(12, seminar.getInt("endSection")) // 20:50
        assertEquals(listOf(6), seminar.getJSONArray("weeks").toList())

        val periods = r.data.getJSONArray("periods")
        assertEquals(12, periods.length())
        assertEquals("09:00", periods.getJSONObject(0).getString("start"))
        assertEquals("09:50", periods.getJSONObject(0).getString("end"))
        assertEquals("20:00", periods.getJSONObject(11).getString("start"))
        assertTrue(r.warnings.any { it.contains("不是整点") })
        assertTrue(r.warnings.any { it.contains("跳过") })
        assertTrue(r.warnings.any { it.contains("自然周") })
        assertFalse(r.data.toString().contains(hash))
    }

    @Test
    fun springTermHasNoHolidayGapAndUnknownTermKeepsTeachingWeeks() {
        val spring = XjtluParser.parse(school, sample, LocalDate.of(2026, 4, 1))
        assertEquals("12", spring.data.getJSONObject("term").getString("xqm"))
        assertEquals("2025", spring.data.getJSONObject("term").getString("xnm"))
        assertEquals((1..4).toList() + (6..13).toList(), spring.data.getJSONArray("courses").getJSONObject(0).getJSONArray("weeks").toList())

        val later = XjtluParser.parse(school, sample, LocalDate.of(2027, 4, 1))
        assertTrue(later.data.isNull("calendar"))
        assertTrue(later.warnings.any { it.contains("对照表") })
        assertEquals((1..4).toList() + (6..13).toList(), later.data.getJSONArray("courses").getJSONObject(0).getJSONArray("weeks").toList())
    }

    @Test
    fun teachingCalendarMath() {
        val cal = XjtluParser.CALENDARS.first { it.term == TermGuess(2025, 1) }
        assertEquals(3, cal.naturalWeek(3))
        assertEquals(5, cal.naturalWeek(4))
        assertEquals(14, cal.naturalWeek(13))
        assertEquals(LocalDate.of(2025, 12, 14), cal.lastDay)
    }

    @Test(expected = ParseException::class)
    fun loginPageIsRejected() {
        XjtluParser.parse(school, "<html><title>UIM Login</title></html>", LocalDate.of(2026, 10, 1))
    }

    @Test
    fun clockConvertsUtc() {
        assertEquals("09:00", XjtluParser.clock("2000-01-01T01:00:00Z").toString())
        assertEquals("14:00", XjtluParser.clock("2000-01-01T14:00:00+08:00").toString())
        assertEquals("09:30", XjtluParser.clock("09:30").toString())
        assertNull(XjtluParser.clock("bad"))
    }

    private fun JSONArray.toList(): List<Int> = (0 until length()).map { getInt(it) }

    @Test fun exactTimesSurviveHourGridAndSkippedWeek() {
        val body = """[{"scheduledDay":0,"moduleId":"ABC","startTime":"09:15","endTime":"10:35","weekPattern":"4"}]"""
        val result = XjtluParser.parse(Schools.byId("xjtlu")!!, body, java.time.LocalDate.parse("2026-09-14"))
        val schedule = top.nyqking.kb.Schedule.parse(org.json.JSONObject().put("data", result.data))
        val slot = schedule.slotsOn(java.time.LocalDate.parse("2026-10-05")).single()
        assertEquals("09:15", slot.start.toString())
        assertEquals("10:35", slot.end.toString())
        assertEquals(5, slot.week)
        assertEquals(slot, top.nyqking.kb.CalendarExport.occurrences(schedule).single())
    }
}
