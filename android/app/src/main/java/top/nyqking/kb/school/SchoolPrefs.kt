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
            if (school.custom) putString(KEY_ADDRESS, customAddress) else remove(KEY_ADDRESS)
        }.apply()
    }

    fun customAddress(ctx: Context): String? = prefs(ctx).getString(KEY_ADDRESS, null)

    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }

    /** 网页登录留下的会话：导入成功后和退出登录时清掉，不在手机上长期保留教务登录状态 */
    fun clearWebSession() {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        }
    }

    /** 网页导入时用的“账号”：不知道学号，只记是哪所学校 */
    fun usernameFor(school: School) = "@" + school.id

    fun schoolOfUsername(username: String?): School? =
        username?.takeIf { it.startsWith("@") }?.let { Schools.byId(it.removePrefix("@")) }
}
