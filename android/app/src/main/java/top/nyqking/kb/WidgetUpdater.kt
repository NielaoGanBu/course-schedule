package top.nyqking.kb

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.os.Bundle
import android.util.TypedValue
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
    // dp：够高时用带节次尺的版式；4×2 一般只放得下 1 行“接下来”，4×3 及以上放 3 行并带标题
    private const val DAY_LAYOUT_MIN_HEIGHT = 170
    private const val DAY_LAYOUT_FULL_HEIGHT = 250
    private const val PAD_H = 18 // 和布局里的左右内边距一致，节次尺按剩下的宽度画

    private val ROWS = listOf(
        intArrayOf(R.id.row1, R.id.row1_time, R.id.row1_room, R.id.row1_name),
        intArrayOf(R.id.row2, R.id.row2_time, R.id.row2_room, R.id.row2_name),
        intArrayOf(R.id.row3, R.id.row3_time, R.id.row3_room, R.id.row3_name),
    )

    fun updateAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, NextClassWidget::class.java))
        update(ctx, mgr, ids)
    }

    fun update(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return cancelTicks(ctx)
        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val schedule = ScheduleStore.load(ctx)
        val content = Content.of(schedule, now)
        for (id in ids) mgr.updateAppWidget(id, views(ctx, content, mgr.getAppWidgetOptions(id)))
        scheduleTicks(ctx, schedule, now)
    }

    private fun views(ctx: Context, c: Content, options: Bundle?): RemoteViews {
        // 竖屏时小组件的宽度是 MIN_WIDTH；还没拿到尺寸时按 4 列算
        val widthDp = (options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0).takeIf { it > 0 } ?: 340
        val ruler = c.ruler?.let { Ruler.draw(ctx, it, (widthDp - 2 * PAD_H).toFloat()) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // 桌面按实际大小挑一个
            return RemoteViews(
                mapOf(
                    SizeF(110f, 60f) to compact(ctx, c),
                    SizeF(180f, DAY_LAYOUT_MIN_HEIGHT.toFloat()) to day(ctx, c, ruler, maxRows = 1, rowsTitle = false),
                    SizeF(180f, DAY_LAYOUT_FULL_HEIGHT.toFloat()) to day(ctx, c, ruler, maxRows = 3, rowsTitle = true),
                ),
            )
        }
        val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0
        return when {
            h >= DAY_LAYOUT_FULL_HEIGHT -> day(ctx, c, ruler, maxRows = 3, rowsTitle = true)
            h >= DAY_LAYOUT_MIN_HEIGHT -> day(ctx, c, ruler, maxRows = 1, rowsTitle = false)
            else -> compact(ctx, c)
        }
    }

    /** 4×1：教室在左，几点在右 */
    internal fun compact(ctx: Context, c: Content): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_next)
        v.setTextViewText(R.id.room, c.room)
        v.setTextViewTextSize(R.id.room, TypedValue.COMPLEX_UNIT_SP, if (c.empty) 20f else 24f)
        // 这么矮放不下“不得翘课”标签，接在课名后面用红字
        val name = if (c.must == null) c.name else SpannableStringBuilder(c.name).apply {
            append(" · ")
            val from = length
            append("不得翘课")
            setSpan(ForegroundColorSpan(ctx.getColor(R.color.negative_ink)), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        v.setTextViewText(R.id.name, name)
        v.setTextColor(R.id.name, ctx.getColor(if (c.empty) R.color.muted else R.color.text))
        v.setViewVisibility(R.id.side, if (c.empty) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.big, c.sideBig)
        v.setTextColor(R.id.big, ctx.getColor(if (c.quiet) R.color.text else R.color.hue))
        v.setTextViewText(R.id.small, c.sideSmall)
        onClickOpen(ctx, v)
        return v
    }

    /** 4×2 / 4×3：状态 → 教室 → 课名和时间 → 接下来 → 节次尺 */
    internal fun day(ctx: Context, c: Content, ruler: Bitmap?, maxRows: Int, rowsTitle: Boolean): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_day)
        v.setTextViewText(R.id.state, c.state)
        v.setTextColor(R.id.state, ctx.getColor(if (c.quiet) R.color.muted else R.color.hue))
        v.setTextViewText(R.id.date_line, c.dateLine)
        v.setTextViewText(R.id.room, c.room)
        v.setTextViewTextSize(R.id.room, TypedValue.COMPLEX_UNIT_SP, if (c.empty) 22f else 30f)
        v.setTextViewText(R.id.name, c.name)
        v.setTextColor(R.id.name, ctx.getColor(if (c.empty) R.color.muted else R.color.text))
        v.setTextViewText(R.id.time, c.time)
        v.setViewVisibility(R.id.time, if (c.time.isEmpty()) View.GONE else View.VISIBLE)
        setMust(v, c)

        val rows = c.rows.take(maxRows)
        // 只放得下一部分时，标题写“还有 N 节”，免得以为后面没课了
        val title = when {
            !rowsTitle || c.rowsTitle.isEmpty() -> ""
            c.restCount > rows.size -> "${c.rowsTitle} ${c.restCount} 节"
            else -> c.rowsTitle
        }
        v.setViewVisibility(R.id.rows, if (rows.isEmpty() && title.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.rows_title, title)
        v.setViewVisibility(R.id.rows_title, if (title.isEmpty()) View.GONE else View.VISIBLE)
        ROWS.forEachIndexed { i, (row, time, room, name) ->
            val r = rows.getOrNull(i)
            v.setViewVisibility(row, if (r == null) View.GONE else View.VISIBLE)
            if (r != null) {
                v.setTextViewText(time, r.time)
                v.setTextViewText(room, r.room)
                v.setTextViewText(name, r.name)
            }
        }

        if (ruler != null) v.setImageViewBitmap(R.id.ruler, ruler)
        v.setViewVisibility(R.id.ruler, if (ruler == null) View.GONE else View.VISIBLE)
        onClickOpen(ctx, v)
        return v
    }

    private fun setMust(v: RemoteViews, c: Content) {
        v.setTextViewText(R.id.must, c.must.orEmpty())
        v.setViewVisibility(R.id.must, if (c.must == null) View.GONE else View.VISIBLE)
    }

    private fun onClickOpen(ctx: Context, v: RemoteViews) {
        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        v.setOnClickPendingIntent(
            R.id.root,
            PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    // ---- 定时刷新 ----
    // 两条闹钟：
    // - 上课、下课、零点：会唤醒手机的精确闹钟，一天十来次。不唤醒的闹钟在 vivo 等系统上，
    //   App 被冻结后常常收不到，状态就停在上一节。
    // - 上课时段里每 5 分钟挪一次节次尺上的“现在”竖线：不唤醒手机，屏幕关着时攒到亮屏再画。
    private const val PROGRESS_MINUTES = 5L
    private const val CODE_BOUNDARY = 0
    private const val CODE_PROGRESS = 1

    private fun tickIntent(ctx: Context, code: Int) = PendingIntent.getBroadcast(
        ctx, code,
        Intent(ctx, NextClassWidget::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun scheduleTicks(ctx: Context, schedule: Schedule?, now: LocalDateTime) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

        val boundary = schedule?.nextChangeAfter(now) ?: now.toLocalDate().plusDays(1).atStartOfDay()
        val boundaryMs = millis(boundary) + 1_000
        val bpi = tickIntent(ctx, CODE_BOUNDARY)
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, boundaryMs, bpi)
        else am.setWindow(AlarmManager.RTC_WAKEUP, boundaryMs, 60_000, bpi)
        WidgetHealth.expectTick(ctx, boundaryMs)

        // 今天第一节上课到最后一节下课之间，竖线每 5 分钟走一格（对齐到整 5 分钟）
        val today = schedule?.slotsOn(now.toLocalDate()).orEmpty()
        val ppi = tickIntent(ctx, CODE_PROGRESS)
        val next = now.plusMinutes(PROGRESS_MINUTES - now.minute % PROGRESS_MINUTES)
        val inSpan = today.isNotEmpty() && !now.isBefore(today.first().startAt) && now.isBefore(today.maxOf { it.endAt })
        if (inSpan && next.isBefore(boundary)) {
            if (exact) am.setExact(AlarmManager.RTC, millis(next) + 1_000, ppi)
            else am.setWindow(AlarmManager.RTC, millis(next) + 1_000, 60_000, ppi)
        } else {
            am.cancel(ppi)
        }
    }

    private fun cancelTicks(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(tickIntent(ctx, CODE_BOUNDARY))
        am.cancel(tickIntent(ctx, CODE_PROGRESS))
        WidgetHealth.expectTick(ctx, 0)
    }

    private fun millis(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // ---- 显示什么 ----
    data class Row(val time: String, val room: String, val name: String)

    data class Content(
        val empty: Boolean = false,
        val state: String,
        val quiet: Boolean,
        val room: String,               // 主角：教室；没课时是一句话标题
        val name: String,               // 课名；没课时是提示
        val time: String = "",
        val must: String? = null,
        val dateLine: String = "",
        val sideBig: String = "",       // 4×1 右侧
        val sideSmall: String = "",
        val rowsTitle: String = "",
        val rows: List<Row> = emptyList(),
        val restCount: Int = 0,
        val ruler: Ruler.Spec? = null,
    ) {
        companion object {
            fun of(s: Schedule?, t: LocalDateTime): Content {
                val today = t.toLocalDate()
                if (s == null) return Content(
                    empty = true, state = "上理课表", quiet = true,
                    room = "还没有课表", name = "打开上理课表登录一次，这里就会显示下一节课",
                )
                val week = s.weekOf(today)
                val dayName = Schedule.DAY_NAMES[today.dayOfWeek.value]
                val dateLine = week?.takeIf { it >= 1 && !s.isAfterTerm(today) }?.let { "$dayName · 第 $it 周" }
                    ?: "${today.monthValue}月${today.dayOfMonth}日 $dayName"

                val live = s.liveAt(t)
                val focus = live ?: s.nextAfter(t) ?: return Content(
                    empty = true, state = "没有课了", quiet = true, dateLine = dateLine,
                    room = if (s.isAfterTerm(today)) "这学期的课上完了" else "后面没有排课",
                    name = "调课或换学期后，在 App 里点“更新课表”",
                )
                val offset = ChronoUnit.DAYS.between(today, focus.date)
                val start = hm(focus.start)
                val end = hm(focus.end)
                val whenText = "${whenLabel(today, focus.date)} ${Schedule.DAY_NAMES[focus.date.dayOfWeek.value]}"
                val reason = s.mustReason(focus)
                val daySlots = s.slotsOn(focus.date)
                val rest = daySlots.filter { it.startAt.isAfter(focus.startAt) }
                return Content(
                    state = when {
                        live != null -> "正在上课 · $end 下课"
                        offset == 0L -> "下一节 · $start 上课"
                        else -> "$whenText · $start 上课"
                    },
                    quiet = live == null && offset > 0,
                    room = focus.course.room.ifEmpty { "未排地点" },
                    name = focus.course.name,
                    time = "$start–$end",
                    must = reason?.let { if (it.isEmpty()) "不得翘课" else "不得翘课 · $it" },
                    dateLine = dateLine,
                    sideBig = if (live != null) "正在上" else start,
                    sideSmall = when {
                        live != null -> "$end 下课"
                        offset == 0L -> "上课"
                        offset <= 2L -> "${whenLabel(today, focus.date)}上课"
                        else -> "${Schedule.DAY_NAMES[focus.date.dayOfWeek.value]}上课"
                    },
                    rowsTitle = when {
                        rest.isEmpty() -> if (offset == 0L) "今天后面没有课了" else ""
                        offset == 0L -> "今天接下来"
                        else -> "${whenLabel(today, focus.date)}还有"
                    },
                    restCount = rest.size,
                    rows = rest.take(3).map { Row(hm(it.start), it.course.room.ifEmpty { "未排地点" }, it.course.name) },
                    ruler = Ruler.Spec(
                        periods = s.periodList(),
                        slots = daySlots,
                        focus = focus,
                        focusMust = reason != null,
                        now = if (offset == 0L) t.toLocalTime() else null,
                    ),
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
