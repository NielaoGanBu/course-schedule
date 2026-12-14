package top.nyqking.kb.school

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import android.webkit.WebView
import org.json.JSONArray
import top.nyqking.kb.BuildConfig
import top.nyqking.kb.ScheduleApi
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 应用内诊断：把登录、页面加载、课表读取、解析每一步的结果记在本机（最多 400 条），
 * 同学可以在 App 里一键复制或分享给开发者。只在本机保存，不会自动上传。
 * 所有内容在写入时就经过 [DiagRedact] 脱敏，导出时再整体过一遍。
 */
object Diagnostics {
    private const val FILE = "diagnostics.json"
    private const val MAX = 400

    // 每次读取在同一后台线程内同步执行，晚返回的网络请求仍属于原来的尝试。
    private class Attempt {
        val id = (1..8).map { ('a'..'z').random() }.joinToString("")
        val start = System.nanoTime()
        var last = start
    }
    private val active = ThreadLocal<Attempt>()
    private var cache: MutableList<DiagEvent>? = null

    private fun file(ctx: Context) = AtomicFile(File(ctx.applicationContext.filesDir, FILE))

    @Synchronized
    fun events(ctx: Context): List<DiagEvent> {
        cache?.let { return it.toList() }
        val list = runCatching {
            val arr = JSONArray(file(ctx).readFully().toString(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(DiagEvent::fromJson) }.toMutableList()
        }.getOrDefault(mutableListOf())
        cache = list
        return list.toList()
    }

    @Synchronized
    fun record(
        ctx: Context,
        level: DiagEvent.Level,
        step: String,
        message: String,
        details: Map<String, String> = emptyMap(),
    ) {
        val list = events(ctx).toMutableList()
        val attempt = active.get()
        val now = System.nanoTime()
        val ms = details["耗时"]?.removeSuffix("ms")?.toLongOrNull()
            ?: attempt?.let { (now - it.last) / 1_000_000 } ?: 0
        list += DiagEvent.safe(level, step, message, details - "耗时", attempt?.id.orEmpty(), ms)
        while (list.size > MAX) list.removeAt(0)
        cache = list
        runCatching {
            val f = file(ctx)
            val out = f.startWrite()
            try {
                out.write(JSONArray(list.map { it.toJson() }).toString().toByteArray(Charsets.UTF_8))
                f.finishWrite(out)
            } catch (e: Exception) {
                f.failWrite(out); throw e
            }
        }
        attempt?.last = System.nanoTime()
    }

    fun info(ctx: Context, step: String, message: String, details: Map<String, String> = emptyMap()) =
        record(ctx, DiagEvent.Level.INFO, step, message, details)
    fun ok(ctx: Context, step: String, message: String, details: Map<String, String> = emptyMap()) =
        record(ctx, DiagEvent.Level.OK, step, message, details)
    fun warn(ctx: Context, step: String, message: String, details: Map<String, String> = emptyMap()) =
        record(ctx, DiagEvent.Level.WARN, step, message, details)
    fun fail(ctx: Context, step: String, message: String, details: Map<String, String> = emptyMap()) =
        record(ctx, DiagEvent.Level.FAIL, step, message, details)

    @Synchronized
    fun clear(ctx: Context) {
        cache = mutableListOf()
        file(ctx).delete()
        reportFile(ctx).delete()
    }

    fun reportFile(ctx: Context) = File(ctx.cacheDir, "exports/multi-diagnostics.txt")

    fun webViewVersion(): String = runCatching {
        WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" }
    }.getOrNull() ?: "未知"

    private fun environment(): Map<String, String> {
        val now = Instant.now()
        val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX")
        return linkedMapOf(
            "App" to "${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Android" to "${Build.VERSION.RELEASE} API ${Build.VERSION.SDK_INT}",
            "设备" to "${Build.BRAND} ${Build.MODEL}",
            "WebView" to webViewVersion(),
            "本地时间" to "${ZoneId.systemDefault()} ${clock.format(now.atZone(ZoneId.systemDefault()))}",
            "北京时间" to clock.format(now.atZone(ZoneId.of("Asia/Shanghai"))),
        )
    }

    fun term(ctx: Context, requested: TermOverride, options: TermOptions, label: String? = null) {
        fun choices(items: List<TermOption>) = items.joinToString(" ", transform = DiagRedact::option).ifEmpty { "无" }
        ok(ctx, "确定请求学期", "星号标记页面默认项", mapOf(
            "学期名称" to label.orEmpty(), "请求学年" to DiagRedact.termCode(requested.yearCode),
            "请求学期" to DiagRedact.termCode(requested.termCode),
            "可选学年" to choices(options.years), "可选学期" to choices(options.terms),
        ))
    }

    fun <T> attempt(ctx: Context, school: School, source: String, target: TermOverride? = null, read: () -> T): T {
        val attempt = Attempt()
        active.set(attempt)
        try {
            ok(ctx, "开始导入", source, environment() + DiagReport.context(school, target))
            val result = read()
            if (result is ParseResult) {
                val term = result.data.optJSONObject("term")
                val details = mapOf("解析成功" to result.courseCount.toString(), "跳过" to "0",
                    "学期" to "${term?.optString("xnm")}/${term?.optString("xqm")}") + result.stats
                ok(ctx, "解析课表", "识别到 ${result.courseCount} 门次课程", details)
                result.warnings.forEach { warn(ctx, "解析警告", it) }
            }
            ok(ctx, "读取完成", "请核对课程和教学周", mapOf("耗时" to ((System.nanoTime() - attempt.start) / 1_000_000).toString()))
            return result
        } catch (e: java.util.concurrent.CancellationException) {
            warn(ctx, "取消读取", "已退出导入")
            throw e
        } catch (e: Exception) {
            val reason = Diagnosis.classify(e)
            val counts = when (e) {
                is ParseException -> e.stats + mapOf("解析代码" to e.code)
                is EmptyTermSchedule -> mapOf("解析成功" to "0", "跳过" to "0")
                else -> emptyMap()
            }
            fail(ctx, "读取失败", reason.advice, counts + mapOf("分类" to reason.name,
                "耗时" to ((System.nanoTime() - attempt.start) / 1_000_000).toString()))
            throw e
        } finally {
            active.remove()
        }
    }

    fun report(ctx: Context, school: School?): String = DiagReport.render(events(ctx), environment(), school)
}

enum class Diagnosis(val advice: String) {
    EMPTY_TERM_SCHEDULE("所选学期还没有排课，可能正值选课期。请改选上一学期重新读取。"),
    LOGIN_EXPIRED("请在学校页面完成登录或重新认证，进入教务首页后再试。"),
    NETWORK_OR_VPN("请检查网络，校外请连接学校 VPN 后重试。"),
    CLEARTEXT_BLOCKED("系统拦截了 HTTP 明文连接，请使用学校的 HTTPS 入口。"),
    PARSER_MISMATCH("返回的课表结构无法识别，请核对学期和课表页面，或分享脱敏报告。"),
    UNKNOWN("请重试，若仍失败请分享脱敏报告。");

    companion object {
        fun classify(e: Throwable): Diagnosis = when {
            e is EmptyTermSchedule || e is ParseException && e.code == "EMPTY_TERM_SCHEDULE" -> EMPTY_TERM_SCHEDULE
            e is ParseException && e.code == "LOGIN_PAGE" -> LOGIN_EXPIRED
            e is ParseException && e.code.startsWith("XJTLU_HTTP_5") -> NETWORK_OR_VPN
            e is NotLoggedInException || e is ScheduleApi.Rejected -> LOGIN_EXPIRED
            e.message?.contains("cleartext", ignoreCase = true) == true -> CLEARTEXT_BLOCKED
            e is java.io.IOException -> NETWORK_OR_VPN
            e is ParseException || e is org.json.JSONException -> PARSER_MISMATCH
            else -> UNKNOWN
        }
    }
}

object DiagReport {
    fun context(school: School, target: TermOverride?) = linkedMapOf(
        "学校" to school.name, "id" to school.id, "system" to school.system.name,
        "entryUrl" to DiagRedact.url(school.entryUrl), "base" to DiagRedact.url(school.base),
        "模式" to if (target == null) "自动识别" else "手动指定",
    ).apply {
        if (target != null) {
            put("请求学年", DiagRedact.termCode(target.yearCode))
            put("请求学期", DiagRedact.termCode(target.termCode))
        }
    }

    fun summary(events: List<DiagEvent>): String {
        val first = events.lastOrNull { it.step == "开始导入" }
        val failure = events.lastOrNull { it.details.containsKey("分类") }
        if (failure != null && (first == null || failure.at >= first.at && failure.session.isEmpty())) {
            return "${failure.details["分类"]}\n${failure.message}"
        }
        if (first == null) return "还没有导入记录"
        val steps = events.filter { it.session == first.session }
        val last = steps.last()
        val term = steps.lastOrNull { "请求学期" in it.details }?.details
        return buildString {
            val label = term?.get("学期名称")?.takeIf { it.isNotBlank() }
                ?: term?.let { listOfNotNull(it["请求学年"]?.takeUnless { year -> year == "默认" }, it["请求学期"]).joinToString("/") }
                ?: steps.lastOrNull { "学期" in it.details }?.details?.get("学期")
            appendLine(listOfNotNull(first.details["学校"], first.details["模式"], label).joinToString(" · "))
            appendLine(last.details["分类"] ?: last.step)
            append(last.message)
            steps.filter { "HTTP" in it.details || it.step == "解析课表" || it == last }.takeLast(5).forEach {
                append("\n${it.step} · ${it.level.name} · ${it.elapsedMs} ms")
            }
        }
    }

    fun render(events: List<DiagEvent>, environment: Map<String, String> = emptyMap(), school: School? = null): String {
        // 导出时再次经过和落盘相同的字段过滤，摘要也只由过滤后的事件生成。
        val safe = events.mapNotNull { DiagEvent.fromJson(it.toJson()) }
        return buildString {
            appendLine("【课表多校测试版 · 脱敏诊断报告】")
            environment.filterKeys { !DiagRedact.isSecretKey(it) }.forEach { (k, v) -> appendLine("$k = ${DiagRedact.detail(k, v)}") }
            school?.let { appendLine("当前学校 = ${DiagRedact.text(it.name)}") }
            appendLine(summary(safe))
            appendLine("—— 导入时间线（本机时间，按尝试编号分组）——")
            val time = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
            safe.forEach { e ->
                val id = e.session.ifEmpty { "页面" }
                appendLine("${time.format(Instant.ofEpochMilli(e.at))} [$id] [${e.level.name}] ${e.step} ${e.elapsedMs} ms  ${e.message}")
                e.details.forEach { (k, v) -> appendLine("    $k = $v") }
            }
        }
    }
}
