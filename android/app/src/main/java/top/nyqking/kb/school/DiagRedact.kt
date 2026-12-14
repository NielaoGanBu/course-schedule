package top.nyqking.kb.school

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** 不向日志传递原文。URL、标题、选项、结构及错误分别投影到允许的字段，再统一过滤。 */
object DiagRedact {
    private val secret = Regex("""(?i)pass(?:word|wd)?|pwd|token|ticket|cookie|session|authorization|secret|captcha|student|user(?:name|id)?|realname|account|credential|学号|姓名|密码|账号|口令|票据|身份证|(?:^|_)(?:xh|xm|xsxm|xh_id|mm|yzm|auth|name|sid|lt|execution)(?:$|_)""")
    fun isSecretKey(key: String) = secret.containsMatchIn(key)

    private val routes = setOf(
        "jwglxt", "kbcx", "xtgl", "cas", "sso", "login", "authserver", "login_slogin.html", "jziotlogin", "shulogin",
        "xskbcx_cxXskbcxIndex.html", "xskbcx_cxXsgrkb.html", "xskbcx_cxXsKb.html", "xskbcx_cxRjc.html",
        "index_cxAreaFive.html", "eams", "shmtu", "home.action", "courseTableForStd.action",
        "courseTableForStd!index.action", "courseTableForStd!courseTable.action", "dataQuery.action",
        "jsxsd", "xskb", "xskb_list.do", "student", "courseSelect", "thisSemesterCurriculum",
        "ajaxStudentSchedule", "curr", "callback", "portal", "pt", "ptapi", "api", "enrollment", "hash",
        "activity", "index", "index.html", "login.html",
    )
    private val queryKeys = setOf("gnmkdm", "layout", "localeKey", "language", "service", "start", "end",
        "planCode", "xnm", "xqm", "semester.id", "xnxq01id", "dataType", "dotype", "setting.kind", "redirect_uri")

    fun site(raw: String?): String = runCatching {
        val host = URI(raw.orEmpty()).host.orEmpty()
        digits(host.split('.').joinToString(".") { if (it.length > 32) "…" else it })
    }.getOrDefault("")

    fun url(raw: String?): String = runCatching {
        val uri = URI(raw.orEmpty())
        require(uri.scheme in listOf("https", "http") && !uri.host.isNullOrBlank())
        val path = uri.rawPath.orEmpty().split('/').joinToString("/") { part ->
            val name = part.substringBefore(';')
            if (name.isEmpty() || name in routes) name else "…"
        }
        val keys = uri.rawQuery.orEmpty().split('&').map { it.substringBefore('=') }
            .filter { it in queryKeys }.distinct().joinToString("&") { "$it=…" }
        val port = if (uri.port in 1..65535) ":${uri.port}" else ""
        "${uri.scheme}://${site(raw)}$port$path" + if (keys.isEmpty()) "" else "?$keys"
    }.getOrDefault("").take(320)

    fun digits(text: String): String = text.replace(Regex("""\d{5,}"""), "…")

    private val assignment = Regex("""(?i)["']?(?:[a-z0-9_.-]*(?:password|passwd|pwd|token|ticket|cookie|session|authorization|secret|student|username|realname|account|credential)[a-z0-9_.-]*|姓名|学号|密码|账号|口令|票据|\b(?:xh|xm|name|mm|sid|auth)\b)["']?\s*(?:[=:：]|\s)\s*.*""")
    fun text(raw: String?, max: Int = 300): String {
        if (raw.isNullOrEmpty()) return ""
        val clean = raw.replace(Regex("""[\p{Cc}\p{Cf}]"""), " ")
            .replace(Regex("""(?i)https?://[^\s"'<>·，]+""")) { url(it.value) }
            .replace(assignment, "…")
            .replace(Regex("""(?i)\b(?:ST-|TGT-|bearer\s+|basic\s+)[^\s]+"""), "…")
            .replace(Regex("""[0-9a-fA-F]{32,}|[A-Za-z0-9_-]{40,}"""), "…")
        return digits(clean).let { if (it.length > max) it.take(max) + "…" else it }
    }

    fun detail(key: String, value: String): String = when {
        key in setOf("字节数", "长度") && value.toIntOrNull() in 0..6_291_456 -> value
        key == "WebView" && value.matches(Regex("""[a-zA-Z0-9._]+ \d+(?:\.\d+){1,4}""")) -> value
        else -> text(value, 2400)
    }

    fun termCode(code: String): String = when {
        code.matches(Regex("""20\d{2}-20\d{2}-[123]|[0-9]{1,4}|[A-Za-z]{1,3}\d{1,3}|curr|(?:FALL|SPRING|SUMMER)""")) -> code
        code.isBlank() -> "默认"
        else -> "…"
    }

    fun option(option: TermOption): String {
        val label = option.label.take(80).filterNot { it.isWhitespace() }
        val safe = label.takeIf { it.matches(Regex("""(?:20\d{2}(?:[-—~至]20\d{2})?学年?)?(?:第?[123一二三]学期|[春夏秋冬]季?(?:学期)?|短学期|小学期)|20\d{2}(?:[-—~至]20\d{2})?(?:学年)?(?:-[123])?""")) }
        return termCode(option.code) + (safe?.let { "($it)" } ?: "") + if (option.selected) "*" else ""
    }

    private val password = Regex("""(?i)<input\b[^>]*\stype\s*=\s*["']?password\b""")
    private val title = Regex("""(?is)<title\b[^>]*>(.*?)</title>""")
    fun loginPage(body: String): Boolean = password.containsMatchIn(body) ||
        Regex("""(?i)登录|统一身份认证|sign in|log ?in""").containsMatchIn(title.find(body)?.groupValues?.get(1).orEmpty())

    private fun fields(obj: JSONObject) = obj.keys().asSequence()
        .filter { it.matches(Regex("""[A-Za-z_][A-Za-z_0-9]{0,39}""")) && !isSecretKey(it) && !Regex("""\d{5}""").containsMatchIn(it) }
        .take(80).toList()

    private fun type(value: Any?): String = when (value) {
        is String -> "string"
        is Number -> "number"
        is Boolean -> "boolean"
        is JSONArray -> "array"
        is JSONObject -> "object"
        else -> "null"
    }

    private val containers = setOf("kbList", "sjkList", "selectCourseList", "dateList", "xkxx", "courses", "activities",
        "data", "result", "timeAndPlaceList", "cells", "acts")
    private fun structure(node: Any?, key: String, out: MutableMap<String, String>, depth: Int = 0) {
        if (depth > 7) return
        when (node) {
            is JSONArray -> {
                out["$key.length"] = node.length().toString()
                node.optJSONObject(0)?.let { first ->
                    out["$key[0]"] = fields(first).joinToString(", ") { "$it:${type(first.opt(it))}" }
                }
                structure(node.opt(0), key, out, depth + 1)
            }
            is JSONObject -> for (name in containers) if (node.has(name)) structure(node.opt(name), name, out, depth + 1)
        }
    }

    fun fingerprint(body: String?, contentType: String? = null): Map<String, String> {
        if (body == null) return mapOf("正文" to "无")
        val out = linkedMapOf("长度" to body.length.toString())
        contentType?.substringBefore(';')?.lowercase()?.let {
            out["Content-Type"] = if (it in setOf("application/json", "text/html", "text/plain", "text/javascript",
                    "application/javascript", "application/xml", "text/xml", "application/xhtml+xml")) it else "其他"
        }
        val trimmed = body.trimStart()
        out["格式"] = when {
            trimmed.startsWith("{") || trimmed.startsWith("[") -> "JSON"
            trimmed.startsWith("<") -> "HTML"
            trimmed.isEmpty() -> "空"
            else -> "其他"
        }
        if (out["格式"] == "JSON") {
            runCatching {
                val root = if (trimmed.startsWith("{")) JSONObject(trimmed) else JSONArray(trimmed)
                if (root is JSONObject) out["字段"] = fields(root).joinToString(",")
                structure(root, "数组", out)
            }.onFailure { out["JSON"] = "解析失败" }
        } else if (out["格式"] == "HTML") {
            // 页面标题常含姓名或学号。只保留已知页面类别词。
            val rawTitle = title.find(body)?.groupValues?.get(1).orEmpty()
            out["标题"] = listOf("统一身份认证", "登录", "教务系统", "课表查询", "我的课表", "课表", "选课")
                .firstOrNull { it in rawTitle } ?: if (rawTitle.isBlank()) "无" else "…"
            out["登录页"] = loginPage(body).toString()
            out["标记"] = (listOf("xnm", "xqm", "semester.id", "xnxq01id", "table0", "TaskActivity", "kbcontent", "<iframe", "<table")
                .map { key -> "${key.removePrefix("<")}×${Regex(Regex.escape(key), RegexOption.IGNORE_CASE).findAll(body).take(999).count()}" }
                + "密码框×${password.findAll(body).take(999).count()}").joinToString(" ")
        }
        return out
    }
}

data class DiagEvent(
    val at: Long,
    val level: Level,
    val step: String,
    val message: String,
    val details: Map<String, String> = emptyMap(),
    val session: String = "",
    val elapsedMs: Long = 0,
) {
    enum class Level(val tag: String) { INFO("信息"), OK("成功"), WARN("注意"), FAIL("失败") }

    fun toJson(): JSONObject = JSONObject()
        .put("at", at).put("level", level.name).put("step", step).put("message", message)
        .put("details", JSONObject(details as Map<*, *>)).put("session", session).put("elapsedMs", elapsedMs)

    companion object {
        fun fromJson(o: JSONObject): DiagEvent? = runCatching {
            val d = o.optJSONObject("details")
            // 旧版事件可能包含服务器返回的自由文本，仅保留步骤和状态。
            val legacy = !o.has("session")
            safe(Level.valueOf(o.getString("level")), o.getString("step"),
                if (legacy) "旧版记录" else o.optString("message"),
                if (legacy) emptyMap() else d?.keys()?.asSequence()?.associateWith { d.optString(it) }.orEmpty(),
                o.optString("session"), o.optLong("elapsedMs")).copy(at = o.getLong("at"))
        }.getOrNull()

        fun safe(level: Level, step: String, message: String, details: Map<String, String> = emptyMap(),
                 session: String = "", elapsedMs: Long = 0) = DiagEvent(
            System.currentTimeMillis(), level, DiagRedact.text(step, 60), DiagRedact.text(message, 400),
            details.entries.take(48).filterNot { DiagRedact.isSecretKey(it.key) }.associate { (k, v) ->
                DiagRedact.text(k, 50) to DiagRedact.detail(k, v)
            }, session.takeIf { it.matches(Regex("[a-z]{8}")) }.orEmpty(), elapsedMs.coerceAtLeast(0),
        )
    }
}
