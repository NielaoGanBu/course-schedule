package top.nyqking.kb

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 画小组件，并约好下一次该刷新的时刻（上课、下课或零点） */
object WidgetUpdater {
    const val ACTION_TICK = "top.nyqking.kb.WIDGET_TICK"
    // dp：高度够时用带日期和“接下来”的版式；4×2 一般只放得下 1 行，4×3 及以上放 3 行
    private const val DAY_LAYOUT_MIN_HEIGHT = 180
    private const val DAY_LAYOUT_FULL_HEIGHT = 250

    private val ROWS = listOf(
        intArrayOf(R.id.row1, R.id.row1_time, R.id.row1_name, R.id.row1_room),
        intArrayOf(R.id.row2, R.id.row2_time, R.id.row2_name, R.id.row2_room),
        intArrayOf(R.id.row3, R.id.row3_time, R.id.row3_name, R.id.row3_room),
    )

    fun updateAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, NextClassWidget::class.java))
        update(ctx, mgr, ids)
    }

    fun update(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return cancelTick(ctx)
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val schedule = ScheduleStore.load(ctx)
        val content = Content.of(schedule, now)
        for (id in ids) mgr.updateAppWidget(id, views(ctx, content, mgr.getAppWidgetOptions(id)))
        scheduleTick(ctx, schedule?.nextChangeAfter(now) ?: now.toLocalDate().plusDays(1).atStartOfDay())
    }

    private fun views(ctx: Context, c: Content, options: Bundle?): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // 桌面按实际大小挑一个：矮的只显示这一节，高的再列出接下来的课
            return RemoteViews(
                mapOf(
                    SizeF(110f, 60f) to render(ctx, c, R.layout.widget_next),
                    SizeF(180f, DAY_LAYOUT_MIN_HEIGHT.toFloat()) to render(ctx, c, R.layout.widget_day, maxRows = 1),
                    SizeF(180f, DAY_LAYOUT_FULL_HEIGHT.toFloat()) to render(ctx, c, R.layout.widget_day, maxRows = 3),
                ),
            )
        }
        val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0
        return when {
            h >= DAY_LAYOUT_FULL_HEIGHT -> render(ctx, c, R.layout.widget_day, maxRows = 3)
            h >= DAY_LAYOUT_MIN_HEIGHT -> render(ctx, c, R.layout.widget_day, maxRows = 1)
            else -> render(ctx, c, R.layout.widget_next)
        }
    }

    private fun render(ctx: Context, c: Content, layout: Int, maxRows: Int = 0): RemoteViews {
        val v = RemoteViews(ctx.packageName, layout)
        v.setTextViewText(R.id.state, c.state)
        v.setTextColor(R.id.state, ctx.getColor(if (c.quiet) R.color.muted else R.color.hue))
        v.setTextViewText(R.id.name, c.name)
        v.setTextViewText(R.id.room, c.room)
        v.setViewVisibility(R.id.room, if (c.room.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.meta, c.meta)
        v.setViewVisibility(R.id.meta, if (c.meta.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.must, c.must.orEmpty())
        v.setViewVisibility(R.id.must, if (c.must == null) View.GONE else View.VISIBLE)

        if (layout == R.layout.widget_day) {
            v.setTextViewText(R.id.date_line, c.dateLine)
            // 只放得下一行时，标题写“还有 N 节”，免得以为后面没课了
            val title = if (c.restCount > maxRows && c.rowsTitle.isNotEmpty()) "${c.rowsTitle} ${c.restCount} 节" else c.rowsTitle
            v.setTextViewText(R.id.rows_title, title)
            v.setViewVisibility(R.id.rows_title, if (title.isEmpty()) View.GONE else View.VISIBLE)
            ROWS.forEachIndexed { i, (row, time, name, room) ->
                val r = if (i < maxRows) c.rows.getOrNull(i) else null
                v.setViewVisibility(row, if (r == null) View.GONE else View.VISIBLE)
                if (r != null) {
                    v.setTextViewText(time, r.time)
                    v.setTextViewText(name, r.name)
                    v.setTextViewText(room, r.room)
                }
            }
        }

        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        v.setOnClickPendingIntent(
            R.id.root,
            PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        return v
    }

    // ---- 定时刷新 ----
    // 不唤醒手机（RTC）：屏幕关着时小组件也看不见，亮屏时系统立刻补发。
    private fun tickIntent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, NextClassWidget::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun scheduleTick(ctx: Context, at: LocalDateTime) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + 1_000
        val pi = tickIntent(ctx)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) am.setExact(AlarmManager.RTC, millis, pi)
        else am.setWindow(AlarmManager.RTC, millis, 60_000, pi)
    }

    private fun cancelTick(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java)?.cancel(tickIntent(ctx))
    }

    // ---- 显示什么 ----
    data class Row(val time: String, val name: String, val room: String)

    data class Content(
        val state: String,
        val quiet: Boolean,
        val name: String,
        val room: String = "",
        val meta: String = "",
        val must: String? = null,
        val dateLine: String = "",
        val rowsTitle: String = "",
        val rows: List<Row> = emptyList(),
        val restCount: Int = 0,
    ) {
        companion object {
            fun of(s: Schedule?, t: LocalDateTime): Content {
                val today = t.toLocalDate()
                if (s == null) return Content(
                    state = "上理课表", quiet = true, name = "还没有课表",
                    meta = "打开 App 登录一次，这里就会显示下一节课",
                )
                val week = s.weekOf(today)
                val dateLine = "${today.monthValue}月${today.dayOfMonth}日 ${Schedule.DAY_NAMES[today.dayOfWeek.value]}" +
                    (week?.takeIf { it >= 1 && !s.isAfterTerm(today) }?.let { " · 第 $it 周" } ?: "")

                val live = s.liveAt(t)
                val focus = live ?: s.nextAfter(t) ?: return Content(
                    state = if (s.isAfterTerm(today)) "这学期的课已经结束" else "后面没有排课",
                    quiet = true, name = "没有课了", dateLine = dateLine,
                )
                val offset = ChronoUnit.DAYS.between(today, focus.date)
                val state = when {
                    live != null -> "正在上课 · ${hm(focus.end)} 下课"
                    offset == 0L -> "下一节 · ${hm(focus.start)} 上课"
                    else -> "${whenLabel(today, focus.date)} ${Schedule.DAY_NAMES[focus.date.dayOfWeek.value]} · ${hm(focus.start)} 上课"
                }
                val reason = s.mustReason(focus)
                val rest = s.slotsOn(focus.date).filter { it.startAt.isAfter(focus.startAt) }
                return Content(
                    state = state,
                    quiet = live == null && offset > 0,
                    name = focus.course.name,
                    room = focus.course.room.ifEmpty { "未排地点" },
                    meta = "${hm(focus.start)}–${hm(focus.end)} · 第 ${focus.course.startSection}–${focus.course.endSection} 节",
                    must = reason?.let { if (it.isEmpty()) "不得翘课" else "不得翘课 · $it" },
                    dateLine = dateLine,
                    rowsTitle = when {
                        rest.isEmpty() -> if (offset == 0L) "今天后面没有课了" else ""
                        offset == 0L -> "今天接下来"
                        else -> "${whenLabel(today, focus.date)}还有"
                    },
                    restCount = rest.size,
                    rows = rest.take(3).map { Row(hm(it.start), it.course.name, it.course.room.ifEmpty { "未排地点" }) },
                )
            }

            private fun whenLabel(today: LocalDate, d: LocalDate) = when (ChronoUnit.DAYS.between(today, d)) {
                0L -> "今天"
                1L -> "明天"
                2L -> "后天"
                else -> "${d.monthValue}月${d.dayOfMonth}日"
            }

            private fun hm(t: java.time.LocalTime) = "%02d:%02d".format(t.hour, t.minute)
        }
    }
}
