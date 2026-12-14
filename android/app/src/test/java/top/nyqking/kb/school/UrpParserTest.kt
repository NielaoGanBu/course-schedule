package top.nyqking.kb.school

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UrpParserTest {
    private val school = Schools.byId("custom-urp")!!

    @Test fun usesOnlyHttpsAndKeepsContextPath() {
        val root = "https://example.edu.cn"
        for (suffix in listOf("/portal", "/portal/", "/portal/login", "/portal/student/courseSelect/thisSemesterCurriculum/index?ignored=1")) {
            assertEquals(root + "/portal", Schools.custom(school, root + suffix)?.base)
        }
        assertEquals(root, Schools.custom(school, root)?.base)
        assertNull(Schools.custom(school, "http://example.edu.cn/"))
        assertNull(Schools.custom(school, "https://user@example.edu.cn/"))
        assertEquals("/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/curr/callback", SchoolImporter.URP_PATH)
    }

    @Test fun pageResponseAndPrivacy() {
        val sample = fixture("urp.json")
        assertTrue(sample.contains("fixture-student"))
        val parsed = SchoolImporter.parsePage(school, JSONObject.quote(sample))
        assertEquals(2, parsed.courseCount)
        assertEquals("3", parsed.stats["跳过"])
        assertTrue(parsed.warnings.any { it.contains("已跳过 3") })
        assertFalse((parsed.data.toString() + parsed.stats + parsed.warnings + DiagRedact.fingerprint(sample)).contains("fixture-student"))
        assertThrows(ParseException::class.java) { SchoolImporter.parsePage(school, JSONObject.quote("{}")) }
    }

    @Test fun rejectEmptyBadSlotsAndMalformedJson() {
        for (raw in listOf("{}", "{\"dateList\":[]}", "{\"xkxx\":null}", "[null]", "{\"selectCourseList\":[{}]}", "{bad")) {
            assertThrows(ParseException::class.java) { LocalImport.parse(school, raw) }
        }
        for ((key, value) in listOf(
            "classDay" to 0, "classDay" to 8, "classSessions" to 0, "classSessions" to "1.5",
            "continuingSession" to 0, "continuingSession" to -1, "continuingSession" to 23,
            "continuingSession" to JSONObject.NULL, "classWeek" to "0000", "classWeek" to JSONObject.NULL,
            "courseName" to JSONObject.NULL,
        )) {
            val sample = JSONObject(fixture("urp-direct.json"))
            sample.getJSONArray("selectCourseList").getJSONObject(0).put(key, value)
            val error = assertThrows(ParseException::class.java) { UrpParser.parse(school, sample.toString()) }
            assertEquals("EMPTY", error.code)
            assertFalse(error.message.orEmpty().contains("fixture-student"))
        }
    }
}
