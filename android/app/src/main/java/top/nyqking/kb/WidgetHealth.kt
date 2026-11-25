package top.nyqking.kb

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 小组件靠闹钟在上课、下课时刷新。vivo、小米、华为等系统会冻结或杀掉不在前台的 App，
 * 闹钟就送不到，小组件停在上一节，要打开 App 才刷新。代码绕不过去，只能请用户在系统设置里放行。
 *
 * 不是每台手机都这样，所以不一上来就弹：记下约好的刷新时刻和真正收到的时刻，
 * 打开 App 时发现约好的那次过了好几分钟都没收到，才告诉用户去哪里改设置。
 */
object WidgetHealth {
    private const val PREFS = "widget_health"
    private const val EXPECTED = "expected_at"   // 约好的上课 / 下课刷新（毫秒）
    private const val ARRIVED = "arrived_at"     // 最近一次真正收到刷新
    private const val SHOWN = "hint_shown_at"
    private const val OFF = "hint_off"
    private const val GRACE_MS = 3 * 60_000L
    private const val REMIND_MS = 24 * 3600_000L // 没点“不再提示”时，最多一天提醒一次

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun expectTick(ctx: Context, at: Long) = prefs(ctx).edit().putLong(EXPECTED, at).apply()

    fun tickArrived(ctx: Context) = prefs(ctx).edit().putLong(ARRIVED, System.currentTimeMillis()).apply()

    /** 桌面上有小组件，而约好的那次刷新过了 3 分钟还没收到 */
    fun missedTick(ctx: Context): Boolean {
        val p = prefs(ctx)
        val expected = p.getLong(EXPECTED, 0)
        if (expected == 0L || System.currentTimeMillis() < expected + GRACE_MS) return false
        if (p.getLong(ARRIVED, 0) >= expected) return false
        val ids = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, NextClassWidget::class.java))
        return ids.isNotEmpty()
    }

    /** 在 App 回到前台、还没重新约刷新之前调用 */
    fun checkAndHint(activity: Activity) {
        val p = prefs(activity)
        if (!missedTick(activity) || p.getBoolean(OFF, false)) return
        if (System.currentTimeMillis() - p.getLong(SHOWN, 0) < REMIND_MS) return
        p.edit().putLong(SHOWN, System.currentTimeMillis()).apply()

        val (brand, steps) = stepsForThisPhone()
        AlertDialog.Builder(activity)
            .setTitle("小组件没能按时刷新")
            .setMessage(
                "${brand}会限制不在前台的 App，小组件到了上课、下课时间也收不到刷新，要打开 App 才会更新。\n\n" +
                    "在系统设置里放行上理课表就好：\n$steps\n\n改好后不用再打开 App，小组件会自己切换。",
            )
            .setPositiveButton("打开应用设置") { _, _ -> openAppSettings(activity) }
            .setNegativeButton("知道了", null)
            .setNeutralButton("不再提示") { _, _ -> p.edit().putBoolean(OFF, true).apply() }
            .show()
    }

    /** 各家叫法不一样，也常随系统版本挪位置，所以让用户在设置里搜关键词，不写死菜单路径 */
    private fun stepsForThisPhone(): Pair<String, String> {
        val m = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        return when {
            "vivo" in m || "iqoo" in m -> "vivo 手机" to
                "1. 打开“设置”，在顶部搜索“自启动”，打开上理课表\n" +
                "2. 再搜索“后台耗电管理”，把上理课表改成“允许后台高耗电”"
            "xiaomi" in m || "redmi" in m || "poco" in m -> "小米手机" to
                "1. 打开“设置”，在顶部搜索“自启动”，打开上理课表\n" +
                "2. 在上理课表的应用信息里，把“省电策略”改成“无限制”"
            "huawei" in m || "honor" in m -> "华为、荣耀手机" to
                "1. 打开“设置”，在顶部搜索“应用启动管理”\n" +
                "2. 找到上理课表，关掉“自动管理”，打开“允许自启动”“允许后台活动”"
            "oppo" in m || "oneplus" in m || "realme" in m -> "这台手机" to
                "1. 打开“设置”，在顶部搜索“自启动”，打开上理课表\n" +
                "2. 在上理课表的应用信息里，进“耗电管理”，打开“允许后台行为”"
            else -> "这台手机" to
                "1. 打开上理课表的应用信息\n" +
                "2. 进“电池”，改成“不受限制”"
        }
    }

    private fun openAppSettings(activity: Activity) {
        runCatching {
            activity.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.packageName)),
            )
        }
    }
}
