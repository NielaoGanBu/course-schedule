package top.nyqking.kb.school

import android.content.Context
import android.webkit.CookieManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset

/**
 * 用 WebView 里同学自己登录得到的会话去请求教务接口。
 * Cookie 每一跳都从系统 CookieManager 取、响应里新的 Cookie 也写回去，所以统一认证的单点登录跳转也能走通。
 * Cookie 只放在请求头里，从不写进诊断和日志。
 */
class CookieHttp(private val ctx: Context, private val userAgent: String, private val session: WebSession) {
    class Response(val url: String, val status: Int, val contentType: String?, val body: String, val hops: Int)

    private val cookies: CookieManager = CookieManager.getInstance()

    fun cookie(url: String): String? = session.whileOpen { cookies.getCookie(url) }

    fun get(url: String, step: String, referer: String? = null, ajax: Boolean = false): Response =
        request(url, step, null, referer, ajax)

    fun post(url: String, step: String, form: Map<String, String>, referer: String? = null, ajax: Boolean = true): Response =
        request(url, step, form, referer, ajax)

    private fun request(start: String, step: String, form: Map<String, String>?, referer: String?, ajax: Boolean): Response {
        var url = start
        var method = if (form != null) "POST" else "GET"
        var body: ByteArray? = form?.entries?.joinToString("&") { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        }?.toByteArray(Charsets.UTF_8)
        var began = System.nanoTime()
        fun timing() = mapOf("耗时" to ((System.nanoTime() - began) / 1_000_000).toString())
        for (hop in 0..10) {
            if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) {
                throw IOException("跳转到了不支持的地址")
            }
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                useCaches = false
                requestMethod = method
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", if (ajax) "application/json, text/javascript, */*; q=0.01" else "text/html,application/xhtml+xml,*/*;q=0.8")
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                if (ajax) setRequestProperty("X-Requested-With", "XMLHttpRequest")
                (referer ?: originOf(url)?.plus("/"))?.let { setRequestProperty("Referer", it) }
                cookie(url)?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Cookie", it) }
            }
            try {
                if (body != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    c.setFixedLengthStreamingMode(body.size)
                    c.outputStream.use { it.write(body) }
                }
                val status = c.responseCode
                session.whileOpen {
                    c.headerFields.entries.filter { it.key.equals("Set-Cookie", true) }
                        .forEach { (_, values) -> values.forEach { cookies.setCookie(url, it) } }
                }
                if (status in 300..399) {
                    val loc = c.getHeaderField("Location") ?: throw IOException("跳转缺少目标地址")
                    val next = URL(URL(url), loc).toString()
                    Diagnostics.ok(ctx, step, "跳转 $status", timing() + mapOf("HTTP" to status.toString(),
                        "从" to DiagRedact.url(url), "到" to DiagRedact.url(next)))
                    began = System.nanoTime()
                    url = next
                    if (status != 307 && status != 308) { method = "GET"; body = null }
                    continue
                }
                val stream = if (status >= 400) c.errorStream else c.inputStream
                val bytes = stream?.use { readLimited(it) } ?: ByteArray(0)
                val type = c.contentType
                val text = String(bytes, charsetOf(type, bytes))
                val details = timing() + mapOf("地址" to DiagRedact.url(url), "HTTP" to status.toString(),
                    "字节数" to bytes.size.toString(), "方法" to method) + DiagRedact.fingerprint(text, type)
                if (status in 200..299) Diagnostics.ok(ctx, step, "已返回", details) else Diagnostics.warn(ctx, step, "HTTP $status", details)
                return Response(url, status, type, text, hop)
            } catch (e: IOException) {
                Diagnostics.fail(ctx, step, "网络错误：${e.javaClass.simpleName}", timing() + mapOf("地址" to DiagRedact.url(url)))
                throw e
            } finally {
                c.disconnect()
            }
        }
        Diagnostics.fail(ctx, step, "跳转次数太多", mapOf("最后地址" to DiagRedact.url(url)))
        throw IOException("跳转次数太多")
    }

    private fun readLimited(input: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > 6 * 1024 * 1024) throw IOException("返回内容太大")
        }
        return out.toByteArray()
    }

    private fun charsetOf(contentType: String?, bytes: ByteArray): Charset {
        val declared = contentType?.let { Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
            ?: Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE)
                .find(String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1))?.groupValues?.get(1)
        return declared?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
    }
}
