package top.nyqking.kb

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object ScheduleApi {
    class Rejected(message: String) : IOException(message)

    fun login(username: String, password: String): JSONObject = request(
        "/api/schedule", JSONObject().put("username", username).put("password", password),
    )

    fun demo(): JSONObject = request("/api/demo")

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
            throw Rejected(error.ifBlank { "课表服务暂时不可用，请稍后重试（$status）。" })
        } finally {
            connection.disconnect()
        }
    }
}
