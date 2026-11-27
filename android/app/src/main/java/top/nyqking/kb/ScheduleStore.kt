package top.nyqking.kb

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.time.Instant

/** 原生界面和桌面小组件共读同一份私有缓存。沿用 1.3 的文件位置和标记格式。 */
object ScheduleStore {
    private fun file(ctx: Context) = AtomicFile(File(ctx.noBackupFilesDir, "schedule.json"))

    class Saved internal constructor(internal val payload: JSONObject, calendar: SchoolCalendar) {
        val schedule = Schedule.parse(payload, calendar)
        val username: String = payload.optString("username")
        val savedAt: Instant? = payload.optLong("savedAt").takeIf { it > 0 }?.let(Instant::ofEpochMilli)
            ?: runCatching { Instant.parse(payload.getJSONObject("data").getString("fetchedAt")) }.getOrNull()
    }

    fun load(ctx: Context): Schedule? = read(ctx)?.schedule

    @Synchronized
    fun read(ctx: Context): Saved? = try {
        val payload = JSONObject(file(ctx).readFully().toString(Charsets.UTF_8))
        Saved(payload, SchoolCalendar.get(ctx))
    } catch (_: FileNotFoundException) {
        null
    } catch (error: Exception) {
        Log.w("ScheduleStore", "Unable to read cached schedule", error)
        null
    }

    @Synchronized
    fun save(ctx: Context, data: JSONObject, username: String): Saved {
        val previous = read(ctx)?.takeIf { it.username.isEmpty() || it.username == username }
        val payload = JSONObject()
            .put("data", data)
            .put("must", previous?.payload?.optJSONObject("must") ?: JSONObject())
            .put("username", username)
            .put("savedAt", System.currentTimeMillis())
        return write(ctx, payload)
    }

    @Synchronized
    fun mark(ctx: Context, course: Schedule.Course, week: Int, value: Schedule.Mark?): Saved {
        val previous = checkNotNull(read(ctx))
        val current = previous.schedule.markFor(course, week)
        val payload = previous.payload
        val must = payload.optJSONObject("must") ?: JSONObject()
        val all = must.optJSONObject("all") ?: JSONObject()
        val one = must.optJSONObject("one") ?: JSONObject()
        val key = Schedule.occurrenceKey(course, week)

        if (value != null || current?.single == true) one.remove(key)
        if (current?.single == false && (value == null || value.single)) all.remove(course.name)
        when (value?.single) {
            true -> one.put(key, value.reason)
            false -> all.put(course.name, value.reason)
            null -> Unit
        }
        return write(ctx, payload.put("must", must.put("all", all).put("one", one)))
    }

    @Synchronized
    fun clear(ctx: Context) = file(ctx).delete()

    private fun write(ctx: Context, payload: JSONObject): Saved {
        val saved = Saved(payload, SchoolCalendar.get(ctx))
        val target = file(ctx)
        val writer = target.startWrite()
        try {
            writer.write(payload.toString().toByteArray(Charsets.UTF_8))
            target.finishWrite(writer)
        } catch (error: Exception) {
            target.failWrite(writer)
            throw error
        }
        return saved
    }
}
