package top.nyqking.kb

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * 网页交来的课表存成 App 私有目录里的一个文件，只给小组件读。
 * 不进系统备份（noBackupFilesDir），不上传到任何地方；网页里退出登录时一起删掉。
 */
object ScheduleStore {
    private const val TAG = "ScheduleStore"
    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "schedule.json")

    /** 网页 KbApp.postMessage 发来的消息：{type:"schedule", data, must} 或 {type:"clear"} */
    fun handleMessage(ctx: Context, message: String) {
        val msg = runCatching { JSONObject(message) }.getOrNull() ?: return
        when (msg.optString("type")) {
            "schedule" -> {
                // 先确认能解析，坏数据不覆盖已有的
                if (runCatching { Schedule.parse(msg) }.isFailure) {
                    Log.w(TAG, "ignored unparsable schedule")
                    return
                }
                val payload = JSONObject().put("data", msg.getJSONObject("data")).put("must", msg.optJSONObject("must") ?: JSONObject())
                val f = file(ctx)
                val tmp = File(f.path + ".tmp")
                tmp.writeText(payload.toString())
                tmp.renameTo(f)
            }
            "clear" -> file(ctx).delete()
            else -> return
        }
        WidgetUpdater.updateAll(ctx)
    }

    fun load(ctx: Context): Schedule? {
        val f = file(ctx)
        if (!f.exists()) return null
        return runCatching { Schedule.parse(JSONObject(f.readText())) }
            .onFailure { Log.w(TAG, "bad stored schedule", it) }
            .getOrNull()
    }
}
