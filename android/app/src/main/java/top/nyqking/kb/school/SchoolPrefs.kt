package top.nyqking.kb.school

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage

/** 多校测试版：记住同学选的学校（自定义学校连同填的地址一起记） */
object SchoolPrefs {
    private const val PREFS = "multi_school"
    private const val KEY_ID = "school_id"
    private const val KEY_ADDRESS = "custom_address"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun selected(ctx: Context): School? {
        val p = prefs(ctx)
        val template = Schools.byId(p.getString(KEY_ID, null)) ?: return null
        if (!template.custom) return template
        return p.getString(KEY_ADDRESS, null)?.let { Schools.custom(template, it) }
    }

    fun select(ctx: Context, school: School, customAddress: String? = null) {
        prefs(ctx).edit().putString(KEY_ID, school.id).apply {
            if (school.custom) putString(KEY_ADDRESS, customAddress?.substringBefore('?')?.substringBefore('#')) else remove(KEY_ADDRESS)
        }.apply()
    }

    fun customAddress(ctx: Context): String? = prefs(ctx).getString(KEY_ADDRESS, null)

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }

    /** WebView 进程共用 Cookie。新页面必须等清除回调后才能导航。 */
    fun clearWebSession(onCleared: () -> Unit = {}) {
        WebStorage.getInstance().deleteAllData()
        val manager = CookieManager.getInstance()
        manager.removeAllCookies {
            manager.flush()
            onCleared()
        }
    }

    /** 兼容旧版的学校入口标记，不能用作个人标识。每份导入另有本机 scheduleId。 */
    fun usernameFor(school: School) = "@" + school.id

    fun schoolOfUsername(username: String?): School? =
        username?.takeIf { it.startsWith("@") }?.let { Schools.byId(it.removePrefix("@")) }
}

/** 每次打开教务页单独使用。即使阻塞的 HTTP 请求晚到，也不能向下一次登录回写 Cookie。 */
class WebSession {
    private var closed = false

    @Synchronized
    fun <T> whileOpen(action: () -> T): T {
        if (closed) throw java.util.concurrent.CancellationException("网页登录已结束")
        return action()
    }

    @Synchronized
    fun close(cleanup: () -> Unit) {
        if (closed) return
        closed = true
        cleanup()
    }

    @Synchronized
    fun isOpen(): Boolean = !closed
}
