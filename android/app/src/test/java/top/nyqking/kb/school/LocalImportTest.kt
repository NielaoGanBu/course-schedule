package top.nyqking.kb.school

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import top.nyqking.kb.Schedule
import java.time.LocalDate

private val forbidden = Regex("cookie|password|ticket|studentId|学号|姓名|https?://|ignored-private", RegexOption.IGNORE_CASE)

@RunWith(Parameterized::class)
class SharedScheduleTest(private val input: String, private val sample: JSONObject) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> {
            val list = JSONArray(fixture("cases.json"))
            return List(list.length()) {
                val row = list.getJSONObject(it)
                arrayOf(row.getString("input"), row)
            }
        }
    }

    @Test fun normalizedSchedule() {
        val today = LocalDate.of(2026, 9, 14)
        val school = Schools.byId(sample.getString("school"))!!
        val text = fixture(input)
        val expected = sample.getJSONObject("expected")
        assertFalse(forbidden.containsMatchIn(text + expected))
        val result = if (input.endsWith(".json")) {
            val payload = JSONObject(text)
            if (school.system != EduSystem.URP) assertEquals(school.system.name.lowercase(), payload.getString("sys"))
            when (school.system) {
                EduSystem.ZHENGFANG -> ZhengfangParser.parse(
                    school, text, payload.getString("xnm"), payload.getString("xqm"),
                    payload.optJSONArray("rjc")?.toString(), payload.optString("calendarText"),
                )
                EduSystem.URP -> UrpParser.parse(school, text, today).also {
                    val local = LocalImport.parse(school, text, today)
                    assertEquals("JSON", local.data.getString("source"))
                    assertEquals(asValue(it.data.getJSONArray("courses")), asValue(local.data.getJSONArray("courses")))
                    assertFalse(Regex("fixture-student|studentName|studentNumber").containsMatchIn(
                        it.data.toString() + it.stats + it.warnings + local.data,
                    ))
                }
                EduSystem.TIMETABLEPLUS -> XjtluParser.parse(school, payload.getJSONArray("activities").toString(), today)
                else -> error("需要为此教务系统补充测试入口")
            }
        } else LocalImport.parse(school, text, today).also {
            assertEquals(if (input.endsWith(".csv")) "CSV" else "HTML", it.data.getString("source"))
        }
        val data = result.data
        assertEquals(school.id, data.getString("school"))
        assertTrue(data.getString("scheduleId").isNotEmpty())
        assertFalse(forbidden.containsMatchIn(data.toString()))
        val schedule = Schedule.parse(JSONObject().put("data", data))
        assertFalse(schedule.isUsst)
        val normalized = JSONObject()
        for (key in listOf("term", "rawTermCode", "periods", "calendar")) normalized.put(key, data.opt(key) ?: JSONObject.NULL)
        normalized.put("periodSource", schedule.periodSource.name.lowercase())
        val courses = data.getJSONArray("courses")
        normalized.put("courses", JSONArray(List(courses.length()) { i ->
            val c = courses.getJSONObject(i)
            JSONObject().apply {
                for (key in c.keys()) if (key != "weeksText" && c.get(key) != "") put(key, c.get(key))
            }
        }))
        assertEquals(asValue(expected), asValue(normalized))
    }

    private fun asValue(value: Any): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { asValue(value.get(it)) }
        is JSONArray -> List(value.length()) { asValue(value.get(it)) }
        JSONObject.NULL -> null
        else -> value
    }
}

class LocalImportTest {
    private val local = Schools.byId("local")!!

    @Test fun rejectsEmptyAndLoginPages() {
        for (text in listOf(
            "", "name,day,start,end,weeks", "<script>{\"kbList\":[]}</script>",
            "<title>登录</title>" + fixture("table.html"), "<input type=password>" + fixture("eams.html"),
            "<html><main>加载中</main></html>",
        )) assertThrows(ParseException::class.java) { LocalImport.parse(local, text) }
        assertThrows(ParseException::class.java) { LocalImport.parse(Schools.byId("usst")!!, fixture("local.csv")) }
    }

    @Test fun rejectsBadCsvAndInvalidFiles() {
        for (row in listOf(
            "Math,1,1,2", "\"Math,1,1,2,1", "Math,8,1,2,1", "Math,monkey,1,2,1", "Math,1,0,1,1",
            "Math,1,2,1,1", "Math,1,1,2,-1", "Math,1,1,2,1、x", "Math,1,1,2,1-99999999999",
        )) assertThrows(ParseException::class.java) { LocalImport.parse(local, "name,day,start,end,weeks\n$row") }
        assertThrows(ParseException::class.java) { LocalImport.parse(local, "中".repeat(LocalImport.MAX_BYTES / 2)) }
        assertThrows(ParseException::class.java) { LocalImport.readUtf8(ByteArray(LocalImport.MAX_BYTES + 1).inputStream()) }
        assertThrows(ParseException::class.java) { LocalImport.readUtf8(byteArrayOf(-1).inputStream()) }
    }

    @Test fun templateAndPrivateFields() {
        val csv = checkNotNull(javaClass.getResourceAsStream("/template.csv")).use { LocalImport.readUtf8(it) }
        val first = LocalImport.parse(local, csv)
        assertEquals(2, first.courseCount)
        assertNotEquals(first.data.getString("scheduleId"), LocalImport.parse(local, csv).data.getString("scheduleId"))
        val html = "<script>throw Error('ignored-private')</script><p>ignored-private</p>" + fixture("table.html")
        val result = LocalImport.parse(local, html)
        assertFalse(forbidden.containsMatchIn(result.data.toString() + result.warnings + result.stats))
    }
}
