package top.nyqking.kb

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScheduleStoreTest {
    private fun data(term: String) = JSONObject(
        """{"term":{"xnm":"2026","xqm":"$term"},"courses":[{"name":"物理","day":1,"startSection":1,"endSection":2,"weeks":[1]}]}"""
    )

    @Test fun personalDataStaysWithItsTerm() {
        val old = ScheduleStore.merge(null, data("3"), "A")
            .put("notes", JSONObject().put("物理", "笔记"))
        val next = ScheduleStore.merge(old, data("12"), "A")
        assertFalse(next.has("notes"))
        assertFalse(ScheduleStore.merge(next, data("3"), "B").has("notes"))
        val restored = ScheduleStore.merge(next, data("3"), "A")
        assertEquals("笔记", restored.getJSONObject("notes").getString("物理"))
    }

    @Test fun onlyReuseDatesForSameTermAndAccount() {
        val old = ScheduleStore.merge(null, data("3").put("calendar", JSONObject().put("start", "2026-09-07")), "A")
        fun refreshed(term: String, user: String) =
            ScheduleStore.merge(old, data(term), user).getJSONObject("data").has("calendar")
        assertTrue(refreshed("3", "A"))
        assertFalse(refreshed("12", "A"))
        assertFalse(refreshed("3", "B"))
    }

    @Test(expected = ScheduleApi.Rejected::class)
    fun emptyRefreshKeepsPreviousSchedule() {
        val old = ScheduleStore.merge(null, data("3"), "A")
        ScheduleStore.merge(old, data("3").put("courses", org.json.JSONArray()), "A")
    }
}
