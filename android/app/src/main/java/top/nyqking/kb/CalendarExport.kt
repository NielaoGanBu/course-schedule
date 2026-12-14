package top.nyqking.kb

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import top.nyqking.kb.ui.hasValidRoom
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 把整学期课表（已按校历处理放假和调休）放进系统日历，或导出成 .ics 文件分享。
 * 系统日历里用一个单独的本地日历「上理课表」，重新同步时整份替换，移除时整个日历删掉，不碰用户别的日程。
 */
object CalendarExport {
    // 多校测试版和上理版可能装在同一台手机上，各用各的本地日历账户，互不覆盖
    private val ACCOUNT = if (BuildConfig.MULTI_SCHOOL) "课表多校测试版" else "上理课表"
    private const val PREFS = "calendar_export"
    private const val KEY_SYNCED = "synced"
    private const val KEY_SCHOOL_ZONE = "school_zone_applied"
    private const val CALENDAR_ZONE = "Asia/Shanghai"

    val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    fun hasPermission(ctx: Context) = PERMISSIONS.all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }

    fun isSynced(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SYNCED, false)

    private fun setSynced(ctx: Context, on: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SYNCED, on).apply()

    /** 整学期每一次课（按日期展开，放假的不在里面，调休补课的在补课那天） */
    fun occurrences(schedule: Schedule): List<Schedule.Slot> =
        schedule.classDays().flatMap { it.asSequence() }.toList()

    private fun asSyncAdapter(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT)
        .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
        .build()

    private fun findCalendar(ctx: Context): Long? = ctx.contentResolver.query(
        CalendarContract.Calendars.CONTENT_URI,
        arrayOf(CalendarContract.Calendars._ID),
        "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?",
        arrayOf(ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL),
        null,
    )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    private fun createCalendar(ctx: Context): Long {
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, ACCOUNT)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, ACCOUNT)
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, ACCOUNT)
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF2556D8.toInt())
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, ACCOUNT)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
            put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, CALENDAR_ZONE)
        }
        val uri = ctx.contentResolver.insert(asSyncAdapter(CalendarContract.Calendars.CONTENT_URI), values)
            ?: error("无法创建日历")
        return uri.lastPathSegment!!.toLong()
    }

    /** 阻塞调用（放 IO 线程）。返回写入的课次数。 */
    @Synchronized
    fun syncToSystem(ctx: Context): Int {
        val schedule = ScheduleStore.load(ctx) ?: error("还没有课表")
        check(schedule.dateOf(1, 1) != null) { "缺少开学日期，原日历已保留" }
        val slots = occurrences(schedule)
        check(slots.isNotEmpty()) { "没有可同步的课次，原日历已保留" }
        val calId = findCalendar(ctx) ?: createCalendar(ctx)
        val resolver = ctx.contentResolver
        // 删除与写入放在同一个事务中，失败时不留下半份日历。
        val ops = arrayListOf(
            ContentProviderOperation.newDelete(asSyncAdapter(CalendarContract.Events.CONTENT_URI))
                .withSelection("${CalendarContract.Events.CALENDAR_ID} = ?", arrayOf(calId.toString()))
                .build(),
        )
        for (s in slots) {
            val c = s.course
            val reason = schedule.mustReason(s)
            ops += ContentProviderOperation.newInsert(asSyncAdapter(CalendarContract.Events.CONTENT_URI))
                .withValue(CalendarContract.Events.CALENDAR_ID, calId)
                .withValue(CalendarContract.Events.TITLE, if (reason != null) "【不得翘课】${c.name}" else c.name)
                .withValue(CalendarContract.Events.EVENT_LOCATION, if (hasValidRoom(c.room)) c.room else "")
                .withValue(CalendarContract.Events.DESCRIPTION, description(s, reason))
                .withValue(CalendarContract.Events.DTSTART, s.startInstant.toEpochMilli())
                .withValue(CalendarContract.Events.DTEND, s.endInstant.toEpochMilli())
                .withValue(CalendarContract.Events.EVENT_TIMEZONE, CALENDAR_ZONE)
                .withValue(CalendarContract.Events.HAS_ALARM, 0)
                .withValue(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_BUSY)
                .build()
        }
        resolver.applyBatch(CalendarContract.AUTHORITY, ops)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_SYNCED, true).putBoolean(KEY_SCHOOL_ZONE, true).apply()
        return slots.size
    }

    @Synchronized
    fun removeFromSystem(ctx: Context) {
        findCalendar(ctx)?.let { id ->
            ctx.contentResolver.delete(
                asSyncAdapter(CalendarContract.Calendars.CONTENT_URI),
                "${CalendarContract.Calendars._ID} = ?",
                arrayOf(id.toString()),
            )
        }
        setSynced(ctx, false)
    }

    /** 课表或标记变了：用户开过同步就静默重写一遍（阻塞，放 IO 线程） */
    fun resyncIfEnabled(ctx: Context) {
        if (!isSynced(ctx) || !hasPermission(ctx)) return
        runCatching { syncToSystem(ctx) }
    }

    @Synchronized
    fun migrateTimeZone(ctx: Context) {
        if (!ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SCHOOL_ZONE, false)) {
            resyncIfEnabled(ctx)
        }
    }

    private fun description(s: Schedule.Slot, reason: String?): String = buildString {
        val c = s.course
        if (c.teacher.isNotBlank()) append("${c.teacher}\n")
        append("第 ${s.week} 周 · ${if (c.startSection == c.endSection) "第 ${c.startSection} 节" else "第 ${c.startSection}–${c.endSection} 节"}")
        if (reason != null) append("\n不得翘课${if (reason.isNotBlank()) "：$reason" else ""}")
        append("\n来自上理课表")
    }

    internal fun icsContent(schedule: Schedule, now: Instant): String {
        val utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        val stamp = utc.format(now)
        val sb = StringBuilder()
        fun line(s: String) {
            // RFC 5545：每行不超过 75 字节，续行以空格开头
            val bytes = s.toByteArray(Charsets.UTF_8)
            if (bytes.size <= 75) {
                sb.append(s).append("\r\n")
                return
            }
            var start = 0
            var first = true
            while (start < s.length) {
                var end = start
                var size = 0
                val limit = if (first) 75 else 74
                while (end < s.length) {
                    val cp = s.codePointAt(end)
                    val n = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
                    if (size + n > limit) break
                    size += n
                    end += Character.charCount(cp)
                }
                sb.append(if (first) "" else " ").append(s, start, end).append("\r\n")
                start = end
                first = false
            }
        }
        fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")

        line("BEGIN:VCALENDAR")
        line("VERSION:2.0")
        line("PRODID:-//kb.nyqking.top//上理课表//ZH")
        line("CALSCALE:GREGORIAN")
        line("X-WR-CALNAME:上理课表")
        for (s in occurrences(schedule)) {
            val c = s.course
            val reason = schedule.mustReason(s)
            line("BEGIN:VEVENT")
            line("UID:${(Schedule.occurrenceKey(c, s.week) + "|" + s.date).hashCode().toUInt()}-${s.date}@kb.nyqking.top")
            line("DTSTAMP:$stamp")
            line("DTSTART:${utc.format(s.startInstant)}")
            line("DTEND:${utc.format(s.endInstant)}")
            line("SUMMARY:${esc(if (reason != null) "【不得翘课】${c.name}" else c.name)}")
            if (hasValidRoom(c.room)) line("LOCATION:${esc(c.room)}")
            line("DESCRIPTION:${esc(description(s, reason))}")
            line("END:VEVENT")
        }
        line("END:VCALENDAR")
        return sb.toString()
    }

    /** 生成 .ics 并返回可分享的 Intent */
    fun icsShareIntent(ctx: Context): Intent {
        val schedule = ScheduleStore.load(ctx) ?: error("还没有课表")
        val content = icsContent(schedule, Instant.now())

        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "usst-kb.ics")
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/calendar")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "上理课表.ics")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "导出课表日历").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
