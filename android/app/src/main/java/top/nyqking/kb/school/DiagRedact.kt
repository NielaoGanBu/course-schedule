package top.nyqking.kb.school

import org.json.JSONArray
import org.json.JSONObject

/**
 * 诊断报告的脱敏规则。报告会被同学发出去，所以：
 * - 不记录密码、Cookie、令牌、登录票据，也不记录页面正文；
 * - 网址只留协议、域名和路径，查询参数只留名字（少数无害的功能代码除外）；
 * - 连续 5 位以上的数字（学号、工号、证件号、学期内部 id 等）一律打码，只留头尾各 2 位；
 * - 每条文字限长。
 * 记录时脱敏一次，导出时再整体脱敏一次，双保险。
 */
object DiagRedact {
    /** 这些查询参数的值是教务的功能代码，留着方便看是哪个接口 */
    private val SAFE_QUERY = setOf("gnmkdm", "dotype", "layout", "localekey", "datatype", "setting.kind")
    private val SECRET_KEY = Regex(
        "(?i)(password|passwd|pwd|mm|token|ticket|cookie|session|jsessionid|auth|secret|sign|code|captcha|yzm|key|lt|execution)",
    )

    fun url(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val noFragment = raw.substringBefore('#')
        val base = noFragment.substringBefore('?')
            .replace(Regex("(?i);jsessionid=[^/?;]*"), "")
            .split('/').joinToString("/") { seg -> if (seg.length > 32 && seg.matches(Regex("[A-Za-z0-9_\\-=.]+"))) "…" else seg }
        val query = noFragment.substringAfter('?', "")
        val kept = query.split('&').filter { it.isNotEmpty() }.joinToString("&") { pair ->
            val key = pair.substringBefore('=')
            if (key.lowercase() in SAFE_QUERY) "$key=${pair.substringAfter('=', "").take(24)}" else "$key=…"
        }
        return digits(if (kept.isEmpty()) base else "$base?$kept").take(200)
    }

    fun digits(text: String): String = text.replace(Regex("\\d{5,}")) { m ->
        val v = m.value
        v.take(2) + "*".repeat(v.length - 4) + v.takeLast(2)
    }

    /** 一般文字：去掉“key=value”里看起来像秘密的值、CAS 票据、长串令牌，再给数字打码 */
    fun text(raw: String?, max: Int = 300): String {
        if (raw.isNullOrEmpty()) return ""
        var s = raw.replace(Regex("https?://[^\\s\"'<>]+")) { url(it.value) }
        s = s.replace(Regex("(?i)\\b([A-Za-z_.]*(?:password|passwd|pwd|token|ticket|cookie|jsessionid|session|secret)[A-Za-z_.]*)\\s*[=:]\\s*[^\\s&;,]+")) {
            "${it.groupValues[1]}=…"
        }
        s = s.replace(Regex("\\bST-[A-Za-z0-9\\-_.]+"), "ST-…")
        s = s.replace(Regex("\\bTGT-[A-Za-z0-9\\-_.]+"), "TGT-…")
        s = s.replace(Regex("\\b[A-Za-z0-9_\\-]{40,}\\b"), "…")
        // 西浦个人课表编号这类 32 位以上的十六进制串（夹在别的字符中间也要打码）
        s = s.replace(Regex("[0-9a-fA-F]{32,}"), "…")
        s = digits(s)
        return if (s.length > max) s.take(max) + "…" else s
    }

    fun isSecretKey(key: String): Boolean = SECRET_KEY.containsMatchIn(key)

    /** 学号这类账号：只留前 2 位和后 2 位 */
    fun account(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return ""
        if (s.length <= 4) return "*".repeat(s.length)
        return s.take(2) + "*".repeat(s.length - 4) + s.takeLast(2)
    }

    /**
     * 抓到的页面 / 接口只记结构，不记内容：长度、标题、是否像登录页、关键标记出现几次、表单提交到哪。
     */
    fun fingerprint(body: String?, contentType: String? = null): Map<String, String> {
        if (body == null) return mapOf("正文" to "无")
        val out = linkedMapOf<String, String>()
        out["长度"] = body.length.toString()
        contentType?.let { out["类型"] = it.substringBefore(';').take(40) }
        val trimmed = body.trimStart()
        out["格式"] = when {
            trimmed.startsWith("{") || trimmed.startsWith("[") -> "JSON"
            trimmed.startsWith("<") -> "HTML"
            trimmed.isEmpty() -> "空"
            else -> "其他"
        }
        Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(body)
            ?.groupValues?.get(1)?.let { out["标题"] = text(TimetableText.decodeEntities(it).trim(), 40) }
        val markers = linkedMapOf(
            "kbList" to "\"kbList\"",
            "TaskActivity" to "TaskActivity",
            "kbcontent" to "kbcontent",
            "表格" to "<table",
            "密码框" to "type=\"password\"",
            "验证码" to "验证码",
            "统一身份认证" to "统一身份认证",
            "登录" to "登录",
            "超时" to "超时",
            "无权" to "无权",
        )
        val counts = markers.mapNotNull { (label, needle) ->
            val n = countOf(body, needle)
            if (n > 0) "$label×$n" else null
        }
        if (counts.isNotEmpty()) out["标记"] = counts.joinToString(" ")
        val actions = Regex("<form[^>]*action=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).findAll(body)
            .map { url(TimetableText.decodeEntities(it.groupValues[1])) }.distinct().take(3).toList()
        if (actions.isNotEmpty()) out["表单"] = actions.joinToString(" | ")
        if (out["格式"] == "JSON") {
            runCatching {
                val keys = if (trimmed.startsWith("{")) JSONObject(trimmed).keys().asSequence().toList()
                else listOf("数组${JSONArray(trimmed).length()}项")
                out["字段"] = keys.filterNot { isSecretKey(it) }.take(12).joinToString(",")
            }.onFailure { out["JSON"] = "解析失败" }
        }
        return out
    }

    private fun countOf(s: String, needle: String): Int {
        var n = 0
        var i = s.indexOf(needle)
        while (i >= 0 && n < 999) { n++; i = s.indexOf(needle, i + needle.length) }
        return n
    }
}

/** 一条诊断记录 */
data class DiagEvent(
    val at: Long,
    val level: Level,
    val step: String,
    val message: String,
    val details: Map<String, String> = emptyMap(),
) {
    enum class Level(val tag: String) { INFO("信息"), OK("成功"), WARN("注意"), FAIL("失败") }

    fun toJson(): JSONObject = JSONObject()
        .put("at", at).put("level", level.name).put("step", step).put("message", message)
        .put("details", JSONObject(details as Map<*, *>))

    companion object {
        fun fromJson(o: JSONObject): DiagEvent? = runCatching {
            val d = o.optJSONObject("details")
            DiagEvent(
                at = o.getLong("at"),
                level = Level.valueOf(o.getString("level")),
                step = o.getString("step"),
                message = o.optString("message"),
                details = d?.keys()?.asSequence()?.associateWith { d.optString(it) }.orEmpty(),
            )
        }.getOrNull()

        /** 记录前统一脱敏 */
        fun safe(level: Level, step: String, message: String, details: Map<String, String> = emptyMap()) = DiagEvent(
            at = System.currentTimeMillis(),
            level = level,
            step = DiagRedact.text(step, 60),
            message = DiagRedact.text(message, 400),
            details = details.entries.take(16).associate { (k, v) ->
                val key = DiagRedact.text(k, 30)
                key to if (DiagRedact.isSecretKey(k) && !k.contains("地址") && !k.contains("网址")) "…" else DiagRedact.text(v, 240)
            },
        )
    }
}
