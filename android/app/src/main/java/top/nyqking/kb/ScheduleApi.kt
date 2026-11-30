package top.nyqking.kb

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class FreeRoom(
    val name: String,
    val building: String,
    val campus: String,
    val seats: Int,
    val type: String,
)

object ScheduleApi {
    class Rejected(message: String) : IOException(message)

    fun login(username: String, password: String): JSONObject = request(
        "/api/schedule", JSONObject().put("username", username).put("password", password),
    )

    fun demo(): JSONObject = request("/api/demo")

    fun fetchGrades(username: String, password: String): JSONObject = request(
        "/api/grades", JSONObject().put("username", username).put("password", password),
    )

    fun demoGrades(): JSONObject = request("/api/demo-grades")

    fun fetchFreeRooms(
        username: String,
        password: String,
        week: Int,
        day: Int,
        sections: List<Int>,
        campus: String = "1",
        building: String = "",
    ): List<FreeRoom> {
        val body = JSONObject()
            .put("username", username)
            .put("password", password)
            .put("week", week)
            .put("day", day)
            .put("sections", JSONArray(sections))
            .put("campus", campus)
            .put("building", building)
        return parseFreeRooms(request("/api/free-rooms", body))
    }

    fun demoFreeRooms(): List<FreeRoom> = parseFreeRooms(request("/api/demo-free-rooms"))

    fun parseFreeRooms(json: JSONObject): List<FreeRoom> {
        val arr = json.optJSONArray("rooms") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").trim()
            if (name.isEmpty()) return@mapNotNull null
            FreeRoom(
                name = name,
                building = o.optString("building", "其他"),
                campus = o.optString("campus"),
                seats = o.optInt("seats", 0),
                type = o.optString("type"),
            )
        }
    }

    private fun request(path: String, body: JSONObject? = null): JSONObject {
        val connection = (URL(BuildConfig.SITE_ORIGIN + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 60_000
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_OK) {
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
            }
            val error = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use {
                runCatching { JSONObject(it.readText()).optString("message") }.getOrDefault("")
            }.orEmpty()
            throw Rejected(error.ifBlank { "服务暂时不可用，请稍后重试（$status）。" })
        } finally {
            connection.disconnect()
        }
    }
}
