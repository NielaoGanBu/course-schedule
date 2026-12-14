package top.nyqking.kb.school

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

internal fun fixture(name: String): String =
    checkNotNull(Schools::class.java.getResourceAsStream("/multi-school/$name")).bufferedReader().use { it.readText() }

class SchoolCatalogTest {
    private val json = checkNotNull(javaClass.getResourceAsStream("/schools.json")).bufferedReader().use { it.readText() }

    @Test fun platformAndRequiredEntries() {
        val rows = Schools.parseCatalog(json)
        assertEquals(rows.filter { "android" in it.platforms }, Schools.all)
        assertEquals(setOf("android"), Schools.byId("usst")!!.platforms)
        for (id in listOf("custom-zf", "custom-eams", "custom-qz", "custom-urp", "local")) {
            assertTrue("web" in Schools.byId(id)!!.platforms)
        }
    }

    @Test fun rejectsInvalidCatalog() {
        val cases = JSONArray(fixture("catalog-invalid.json"))
        for (i in 0 until cases.length()) {
            val mutation = cases.getJSONObject(i)
            val sample = JSONObject(json)
            val schools = sample.getJSONArray("schools")
            val shu = (0 until schools.length()).map { schools.getJSONObject(it) }.single { it.getString("id") == "shu" }
            shu.put(mutation.getString("key"), mutation.get("value"))
            assertThrows(Exception::class.java) { Schools.parseCatalog(sample.toString()) }
        }
        for (key in listOf("id", "name", "shortName", "level", "system", "base", "entryUrl", "termCodes", "note", "webHow", "platforms", "custom")) {
            val sample = JSONObject(json)
            sample.getJSONArray("schools").getJSONObject(0).remove(key)
            assertThrows(Exception::class.java) { Schools.parseCatalog(sample.toString()) }
        }
    }
}
