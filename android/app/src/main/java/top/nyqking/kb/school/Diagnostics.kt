package top.nyqking.kb.school

import android.content.Context
import android.os.Build
import android.util.AtomicFile
import android.webkit.WebView
import org.json.JSONArray
import top.nyqking.kb.BuildConfig
import top.nyqking.kb.ScheduleStore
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
        list += DiagEvent.safe(level, step, message, details)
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
    }

    private val TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    private val FULL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    fun webViewVersion(): String = runCatching {
        WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" }
    }.getOrNull() ?: "未知"

    /** 生成可以直接发给开发者的纯文字报告 */
    fun report(ctx: Context, school: School?): String {
        val saved = runCatching { ScheduleStore.read(ctx) }.getOrNull()
        val events = events(ctx).takeLast(160)
        val sb = StringBuilder()
        sb.appendLine("【课表多校测试版 · 诊断报告】")
        sb.appendLine("生成时间：${FULL.format(Instant.now())}")
        sb.appendLine("App：${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）${if (BuildConfig.DEBUG) " 调试包" else ""}")
        sb.appendLine("手机：${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
        sb.appendLine("WebView：${webViewVersion()}")
        sb.appendLine(
            "学校：" + (school?.let { "${it.name}（${it.system.label}，${it.level.badge}）" + if (it.custom) " 地址 ${DiagRedact.site(it.entryUrl)}" else "" } ?: "未选择"),
        )
        if (saved != null) {
            val data = saved.payload.optJSONObject("data")
            val term = data?.optJSONObject("term")
            sb.appendLine(
                "已保存课表：${saved.schedule.courses.count { !it.isCustom }} 门课 · 学期 ${term?.optString("xnm")}/${term?.optString("xqm")}" +
                    " · 节次时间${if ((data?.optJSONArray("periods")?.length() ?: 0) > 0) "有" else "无"}" +
                    " · 开学日期${if (data?.optJSONObject("calendar") != null) "有" else "无"}",
            )
        } else {
            sb.appendLine("已保存课表：无")
        }
        sb.appendLine("—— 步骤记录（最近 ${events.size} 条，越往下越新）——")
        for (e in events) {
            sb.append(TIME.format(Instant.ofEpochMilli(e.at))).append(" [").append(e.level.tag).append("] ")
                .append(e.step).append("：").append(e.message).appendLine()
            if (e.details.isNotEmpty()) {
                sb.append("    ").appendLine(e.details.entries.joinToString(" · ") { "${it.key}=${it.value}" })
            }
        }
        sb.appendLine("——")
        sb.appendLine("说明：报告只记步骤和结构，不含密码、Cookie、登录票据和页面内容；学号等长数字已打码。")
        // 导出前再整体过一遍脱敏，防止哪里漏了
        return sb.lines().joinToString("\n") { DiagRedact.text(it, 1000) }
    }
}
