package top.nyqking.kb

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import top.nyqking.kb.ui.hasValidRoom
import top.nyqking.kb.ui.sectionsText
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** 统一刷新全部 5 种桌面小组件，并共用同一套闹钟定时调度（零额外耗电）。 */
object WidgetUpdater {
    const val ACTION_TICK = "top.nyqking.kb.WIDGET_TICK"
    const val EXTRA_OPEN_WEEK = "open_week"

    private const val DAY_LAYOUT_MIN_HEIGHT = 170
    private const val DAY_LAYOUT_FULL_HEIGHT = 250
    private const val PAD_H = 18

    private val ALL_PROVIDERS = listOf(
        NextClassWidget::class.java,
        SquareNextWidget::class.java,
        ObsidianNextWidget::class.java,
        TodayAgendaWidget::class.java,
        WeekGridWidget::class.java,
    )

    private val NEXT_ROWS = listOf(
        intArrayOf(R.id.row1, R.id.row1_time, R.id.row1_room, R.id.row1_name),
        intArrayOf(R.id.row2, R.id.row2_time, R.id.row2_room, R.id.row2_name),
        intArrayOf(R.id.row3, R.id.row3_time, R.id.row3_room, R.id.row3_name),
    )

    private val AGENDA_ROWS = listOf(
        intArrayOf(R.id.ag_row1, R.id.ag_bar1, R.id.ag_name1, R.id.ag_sub1, R.id.ag_room1),
        intArrayOf(R.id.ag_row2, R.id.ag_bar2, R.id.ag_name2, R.id.ag_sub2, R.id.ag_room2),
        intArrayOf(R.id.ag_row3, R.id.ag_bar3, R.id.ag_name3, R.id.ag_sub3, R.id.ag_room3),
        intArrayOf(R.id.ag_row4, R.id.ag_bar4, R.id.ag_name4, R.id.ag_sub4, R.id.ag_room4),
        intArrayOf(R.id.ag_row5, R.id.ag_bar5, R.id.ag_name5, R.id.ag_sub5, R.id.ag_room5),
    )

    fun hasAnyWidget(ctx: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(ctx)
        return ALL_PROVIDERS.any { mgr.getAppWidgetIds(ComponentName(ctx, it)).isNotEmpty() }
    }

    fun updateAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val nextIds = mgr.getAppWidgetIds(ComponentName(ctx, NextClassWidget::class.java))
        val squareIds = mgr.getAppWidgetIds(ComponentName(ctx, SquareNextWidget::class.java))
        val obsidianIds = mgr.getAppWidgetIds(ComponentName(ctx, ObsidianNextWidget::class.java))
        val agendaIds = mgr.getAppWidgetIds(ComponentName(ctx, TodayAgendaWidget::class.java))
        val weekIds = mgr.getAppWidgetIds(ComponentName(ctx, WeekGridWidget::class.java))

        val total = nextIds.size + squareIds.size + obsidianIds.size + agendaIds.size + weekIds.size
        if (total == 0) return cancelTicks(ctx)

        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val schedule = ScheduleStore.load(ctx)
        val content = Content.of(schedule, now)

        for (id in nextIds) mgr.updateAppWidget(id, nextViews(ctx, content, mgr.getAppWidgetOptions(id)))
        for (id in squareIds) mgr.updateAppWidget(id, square(ctx, content))
        for (id in obsidianIds) mgr.updateAppWidget(id, obsidian(ctx, content, mgr.getAppWidgetOptions(id)))
        for (id in agendaIds) mgr.updateAppWidget(id, agenda(ctx, schedule, now, mgr.getAppWidgetOptions(id)))
        for (id in weekIds) mgr.updateAppWidget(id, weekGrid(ctx, schedule, now, mgr.getAppWidgetOptions(id)))

        scheduleTicks(ctx, schedule, now)
    }

    // ---- 1. 下一节课（全能自适应 4×1 / 4×2 / 4×3） ----

    private fun nextViews(ctx: Context, c: Content, options: Bundle?): RemoteViews {
        val widthDp = (options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0).takeIf { it > 0 } ?: 340
        val ruler = c.ruler?.let { Ruler.draw(ctx, it, (widthDp - 2 * PAD_H).toFloat()) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
        v.setTextViewText(R.id.room, c.heroTitle)
        v.setTextViewTextSize(R.id.room, TypedValue.COMPLEX_UNIT_SP, if (c.empty) 19f else 23f)
        val name = if (c.must == null) c.heroSubtitle else SpannableStringBuilder(c.heroSubtitle).apply {
            append(" · ")
            val from = length
            append("不得翘课")
            setSpan(ForegroundColorSpan(ctx.getColor(R.color.negative)), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        v.setTextViewText(R.id.name, name)
        v.setTextColor(R.id.name, ctx.getColor(if (c.empty) R.color.muted else R.color.text))
        v.setViewVisibility(R.id.side, if (c.empty) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.big, c.sideBig)
        v.setTextColor(R.id.big, ctx.getColor(if (c.must != null) R.color.negative else if (c.quiet) R.color.text else R.color.hue))
        v.setTextViewText(R.id.small, c.sideSmall)
        onClickOpen(ctx, v)
        return v
    }

    /** 4×2 / 4×3：状态 → 教室 → 课名和时间 → 接下来 → 精密节次尺 */
    internal fun day(ctx: Context, c: Content, ruler: Bitmap?, maxRows: Int, rowsTitle: Boolean): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_day)
        v.setTextViewText(R.id.state, c.state)
        v.setTextColor(R.id.state, ctx.getColor(if (c.must != null) R.color.negative else if (c.quiet) R.color.muted else R.color.hue))
        v.setTextViewText(R.id.date_line, c.dateLine)
        v.setTextViewText(R.id.room, c.heroTitle)
        v.setTextViewTextSize(R.id.room, TypedValue.COMPLEX_UNIT_SP, if (c.empty) 22f else 29f)
        v.setTextViewText(R.id.name, c.heroSubtitle)
        v.setTextColor(R.id.name, ctx.getColor(if (c.empty) R.color.muted else R.color.text))
        v.setTextViewText(R.id.time, c.time)
        v.setViewVisibility(R.id.time, if (c.time.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.must, c.must.orEmpty())
        v.setViewVisibility(R.id.must, if (c.must == null) View.GONE else View.VISIBLE)

        val rows = c.rows.take(maxRows)
        val title = when {
            !rowsTitle || c.rowsTitle.isEmpty() -> ""
            c.restCount > rows.size -> "${c.rowsTitle} ${c.restCount} 节"
            else -> c.rowsTitle
        }
        v.setViewVisibility(R.id.rows, if (rows.isEmpty() && title.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.rows_title, title)
        v.setViewVisibility(R.id.rows_title, if (title.isEmpty()) View.GONE else View.VISIBLE)
        NEXT_ROWS.forEachIndexed { i, (row, time, room, name) ->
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

    // ---- 2. 极简方块 (2×2) ----

    internal fun square(ctx: Context, c: Content): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_square)
        val isMust = c.must != null
        v.setTextViewText(R.id.sq_state, "● ${c.shortState}")
        v.setTextColor(
            R.id.sq_state,
            ctx.getColor(if (isMust) R.color.negative else if (c.quiet || c.empty) R.color.muted else R.color.hue),
        )
        v.setInt(
            R.id.sq_state,
            "setBackgroundResource",
            when {
                isMust -> R.drawable.must_bg
                c.quiet || c.empty -> R.drawable.widget_pill_muted
                else -> R.drawable.widget_pill_accent
            },
        )
        v.setTextViewText(R.id.sq_badge, if (c.empty) "" else c.shortBadge)
        v.setTextViewText(R.id.sq_room, c.heroTitle)
        v.setTextViewTextSize(
            R.id.sq_room,
            TypedValue.COMPLEX_UNIT_SP,
            when {
                c.empty -> 18f
                c.heroTitle.length >= 7 -> 20f
                else -> 25f
            },
        )
        v.setTextViewText(R.id.sq_name, c.heroSubtitle)
        v.setTextColor(R.id.sq_name, ctx.getColor(if (c.empty) R.color.muted else R.color.text))
        v.setTextViewText(R.id.sq_must, c.must.orEmpty())
        v.setViewVisibility(R.id.sq_must, if (isMust) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.sq_time, c.time)
        v.setTextViewText(R.id.sq_sec, c.sections)
        onClickOpen(ctx, v)
        return v
    }

    // ---- 3. 曜石微光 (4×2 永暗玻璃流光风格) ----

    internal fun obsidian(ctx: Context, c: Content, options: Bundle?): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_obsidian)
        val isMust = c.must != null
        v.setInt(
            R.id.root,
            "setBackgroundResource",
            if (isMust) R.drawable.widget_obsidian_must_bg else R.drawable.widget_obsidian_bg,
        )
        v.setTextViewText(R.id.ob_state, "● ${c.state}")
        v.setTextColor(
            R.id.ob_state,
            ctx.getColor(if (isMust) R.color.obsidian_must else if (c.quiet || c.empty) R.color.obsidian_muted else R.color.obsidian_accent),
        )
        v.setInt(
            R.id.ob_state,
            "setBackgroundResource",
            if (isMust) R.drawable.widget_obsidian_must_pill else R.drawable.widget_obsidian_pill,
        )
        v.setTextViewText(R.id.ob_must, c.must.orEmpty())
        v.setViewVisibility(R.id.ob_must, if (isMust) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.ob_date, c.dateLine)

        v.setTextViewText(R.id.ob_room, c.heroTitle)
        v.setTextViewTextSize(R.id.ob_room, TypedValue.COMPLEX_UNIT_SP, if (c.empty) 20f else 28f)
        val sub = if (c.empty) c.heroSubtitle else listOf(c.heroSubtitle, c.sections).filter { it.isNotBlank() }.joinToString(" · ")
        v.setTextViewText(R.id.ob_name, sub)

        v.setViewVisibility(R.id.ob_side, if (c.empty) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.ob_time_big, c.sideBig)
        v.setTextViewText(R.id.ob_time_sub, c.sideSmall)

        val widthDp = (options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0).takeIf { it > 0 } ?: 340
        val ruler = c.ruler?.let { Ruler.draw(ctx, it, (widthDp - 2 * PAD_H).toFloat(), forceObsidian = true) }
        if (ruler != null) v.setImageViewBitmap(R.id.ob_ruler, ruler)
        v.setViewVisibility(R.id.ob_ruler, if (ruler == null) View.GONE else View.VISIBLE)
        onClickOpen(ctx, v)
        return v
    }

    // ---- 4. 今日日程 · 时间轴 ----

    internal fun agenda(ctx: Context, schedule: Schedule?, now: LocalDateTime, options: Bundle?): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_agenda)
        val today = now.toLocalDate()
        val heightDp = (options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0).takeIf { it > 0 } ?: 240
        val maxItems = when {
            heightDp < 165 -> 2
            heightDp < 215 -> 3
            heightDp < 275 -> 4
            else -> 5
        }

        if (schedule == null) {
            v.setTextViewText(R.id.ag_title, "上理课表")
            v.setTextViewText(R.id.ag_badge, "未登录")
            v.setTextViewText(R.id.ag_empty, "打开上理课表登录一次，桌面即可显示完整今日日程。")
            v.setViewVisibility(R.id.ag_empty, View.VISIBLE)
            AGENDA_ROWS.forEach { v.setViewVisibility(it[0], View.GONE) }
            v.setViewVisibility(R.id.ag_more, View.GONE)
            onClickOpen(ctx, v)
            return v
        }

        val todaySlots = schedule.slotsOn(today)
        val allDoneToday = todaySlots.isNotEmpty() && todaySlots.all { !now.isBefore(it.endAt) }
        // 今天没课或全上完了，自动贴心预告下一个上课日
        var displayDate = today
        var displaySlots = todaySlots
        var isPreview = false
        if (todaySlots.isEmpty() || allDoneToday) {
            val next = findNextDaySlots(schedule, today)
            if (next != null) {
                displayDate = next.first
                displaySlots = next.second
                isPreview = true
            }
        }

        val rel = when (ChronoUnit.DAYS.between(today, displayDate)) {
            0L -> "${displayDate.monthValue}月${displayDate.dayOfMonth}日 ${Schedule.DAY_NAMES[displayDate.dayOfWeek.value]}"
            1L -> "明天 · ${Schedule.DAY_NAMES[displayDate.dayOfWeek.value]}"
            2L -> "后天 · ${Schedule.DAY_NAMES[displayDate.dayOfWeek.value]}"
            else -> "${displayDate.monthValue}月${displayDate.dayOfMonth}日 ${Schedule.DAY_NAMES[displayDate.dayOfWeek.value]}"
        }
        v.setTextViewText(R.id.ag_title, rel)

        val displayWeek = schedule.weekOf(displayDate)
        val todayOff = schedule.dayInfo(today)?.takeIf { it.off }
        val badgeText = buildString {
            if (isPreview && todayOff != null) append("今天${todayOff.name.ifBlank { "放假" }} · ")
            if (isPreview) append("预告 · ")
            if (displayWeek != null && displayWeek >= 1) append("第 $displayWeek 周 · ")
            append("${displaySlots.size} 门课")
        }
        v.setTextViewText(R.id.ag_badge, badgeText)
        v.setInt(R.id.ag_badge, "setBackgroundResource", if (isPreview) R.drawable.widget_pill_muted else R.drawable.widget_pill_accent)
        v.setTextColor(R.id.ag_badge, ctx.getColor(if (isPreview) R.color.muted else R.color.hue))

        if (displaySlots.isEmpty()) {
            v.setTextViewText(R.id.ag_empty, if (schedule.isAfterTerm(today)) "这学期的课已经全部上完了。" else "近期没有安排课程。")
            v.setViewVisibility(R.id.ag_empty, View.VISIBLE)
            AGENDA_ROWS.forEach { v.setViewVisibility(it[0], View.GONE) }
            v.setViewVisibility(R.id.ag_more, View.GONE)
            onClickOpen(ctx, v)
            return v
        }

        v.setViewVisibility(R.id.ag_empty, View.GONE)
        val shown = displaySlots.take(maxItems)
        AGENDA_ROWS.forEachIndexed { i, (rowId, barId, nameId, subId, roomId) ->
            val slot = shown.getOrNull(i)
            v.setViewVisibility(rowId, if (slot == null) View.GONE else View.VISIBLE)
            if (slot != null) {
                val course = slot.course
                val isLive = !isPreview && !now.isBefore(slot.startAt) && now.isBefore(slot.endAt)
                val isDone = !isPreview && !now.isBefore(slot.endAt)
                val mustReason = schedule.mustReason(slot)
                val isMust = mustReason != null

                val barRes = when {
                    isLive -> R.drawable.widget_bar_live
                    isMust -> R.drawable.widget_bar_must
                    isDone -> R.drawable.widget_bar_done
                    else -> R.drawable.widget_bar_upcoming
                }
                v.setImageViewResource(barId, barRes)
                v.setTextViewText(nameId, course.name)
                v.setTextColor(
                    nameId,
                    ctx.getColor(if (isLive) R.color.hue else if (isDone) R.color.muted else R.color.text),
                )
                val timeStr = "${hm(slot.start)}–${hm(slot.end)}"
                val subStr = when {
                    isLive -> "正在上课 · $timeStr"
                    isMust -> "$timeStr · ${if (mustReason.isBlank()) "不得翘课" else "不得翘课 · $mustReason"}"
                    else -> "$timeStr · ${course.sectionsText()}"
                }
                v.setTextViewText(subId, subStr)
                v.setTextColor(
                    subId,
                    ctx.getColor(if (isLive) R.color.hue else if (isMust) R.color.negative else R.color.muted),
                )
                v.setTextViewText(roomId, course.room.ifBlank { "未排地点" })
                v.setTextColor(roomId, ctx.getColor(if (isDone) R.color.muted else R.color.text))
            }
        }

        val overflow = displaySlots.size - shown.size
        v.setViewVisibility(R.id.ag_more, if (overflow > 0) View.VISIBLE else View.GONE)
        if (overflow > 0) v.setTextViewText(R.id.ag_more, "还有 $overflow 门课，点击查看完整课表")
        onClickOpen(ctx, v)
        return v
    }

    // ---- 5. 本周课表 · 迷你周视图 ----

    internal fun weekGrid(ctx: Context, schedule: Schedule?, now: LocalDateTime, options: Bundle?): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_week)
        if (schedule == null) {
            v.setTextViewText(R.id.wk_title, "本周课表")
            v.setTextViewText(R.id.wk_sub, "")
            v.setViewVisibility(R.id.wk_grid, View.GONE)
            v.setViewVisibility(R.id.wk_empty, View.VISIBLE)
            onClickOpen(ctx, v, openWeek = true)
            return v
        }

        val today = now.toLocalDate()
        val week = schedule.currentDisplayWeek(today)
        val curW = schedule.weekOf(today)
        val tag = when {
            curW != null && week == curW -> " · 本周"
            curW != null && week == curW + 1 -> " · 下周"
            else -> ""
        }
        val count = schedule.weekView(week).items.count { !it.cancelled }
        v.setTextViewText(R.id.wk_title, "第 $week 周$tag")
        v.setTextViewText(R.id.wk_sub, "$count 次课")

        val widthDp = ((options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0).takeIf { it > 0 } ?: 340) - 24
        val heightDp = ((options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0).takeIf { it > 0 } ?: 320) - 52
        val bmp = WeekWidgetRenderer.draw(
            ctx, schedule, week, now,
            widthDp = widthDp.coerceAtLeast(200).toFloat(),
            heightDp = heightDp.coerceAtLeast(160).toFloat(),
        )
        if (bmp != null) {
            v.setImageViewBitmap(R.id.wk_grid, bmp)
            v.setViewVisibility(R.id.wk_grid, View.VISIBLE)
            v.setViewVisibility(R.id.wk_empty, View.GONE)
        } else {
            v.setViewVisibility(R.id.wk_grid, View.GONE)
            v.setViewVisibility(R.id.wk_empty, View.VISIBLE)
        }
        onClickOpen(ctx, v, openWeek = true)
        return v
    }

    private fun onClickOpen(ctx: Context, v: RemoteViews, openWeek: Boolean = false) {
        val open = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_OPEN_WEEK, openWeek)
        val reqCode = if (openWeek) 2 else 0
        v.setOnClickPendingIntent(
            R.id.root,
            PendingIntent.getActivity(ctx, reqCode, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    // ---- 定时刷新（全部小组件共享两条闹钟） ----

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

    private fun findNextDaySlots(schedule: Schedule, today: LocalDate): Pair<LocalDate, List<Schedule.Slot>>? {
        for (i in 1..14) {
            val d = today.plusDays(i.toLong())
            if (schedule.isAfterTerm(d)) return null
            val slots = schedule.slotsOn(d)
            if (slots.isNotEmpty()) return d to slots
        }
        return null
    }

    private fun hm(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)

    // ---- 公共数据模型 ----

    data class Row(val time: String, val room: String, val name: String)

    data class Content(
        val empty: Boolean = false,
        val state: String,
        val shortState: String = state,
        val shortBadge: String = "",
        val quiet: Boolean,
        val heroTitle: String,          // 大字：有效教室；若未排地点则自动让给课名
        val heroSubtitle: String,       // 副标题：课名（若未排地点则写“未排地点”）
        val time: String = "",
        val sections: String = "",
        val must: String? = null,
        val dateLine: String = "",
        val sideBig: String = "",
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
                    empty = true,
                    state = "上理课表",
                    shortState = "未登录",
                    quiet = true,
                    heroTitle = "还没有课表",
                    heroSubtitle = "打开上理课表登录一次即可显示",
                )
                val week = s.weekOf(today)
                val dayName = Schedule.DAY_NAMES[today.dayOfWeek.value]
                val dateLine = week?.takeIf { it >= 1 && !s.isAfterTerm(today) }?.let { "$dayName · 第 $it 周" }
                    ?: "${today.monthValue}月${today.dayOfMonth}日 $dayName"

                val live = s.liveAt(t)
                val focus = live ?: s.nextAfter(t) ?: return Content(
                    empty = true,
                    state = "没有课了",
                    shortState = "已结束",
                    quiet = true,
                    dateLine = dateLine,
                    heroTitle = if (s.isAfterTerm(today)) "本学期已结束" else "后面没有排课",
                    heroSubtitle = "调课或换学期后在 App 内更新",
                )
                val offset = ChronoUnit.DAYS.between(today, focus.date)
                val start = hm(focus.start)
                val end = hm(focus.end)
                val whenText = "${whenLabel(today, focus.date)} ${Schedule.DAY_NAMES[focus.date.dayOfWeek.value]}"
                val reason = s.mustReason(focus)
                val daySlots = s.slotsOn(focus.date)
                val rest = daySlots.filter { it.startAt.isAfter(focus.startAt) }

                val validRoom = hasValidRoom(focus.course.room)
                val heroTitle = if (validRoom) focus.course.room else focus.course.name
                val heroSubtitle = if (validRoom) focus.course.name else focus.course.room.ifBlank { "未排地点" }

                return Content(
                    state = when {
                        live != null -> "正在上课 · $end 下课"
                        offset == 0L -> "下一节 · $start 上课"
                        else -> "$whenText · $start 上课"
                    },
                    shortState = when {
                        live != null -> "正在上课"
                        offset == 0L -> "下一节"
                        else -> whenLabel(today, focus.date)
                    },
                    shortBadge = if (live != null) "${end}下课" else start,
                    quiet = live == null && offset > 0,
                    heroTitle = heroTitle,
                    heroSubtitle = heroSubtitle,
                    time = "$start–$end",
                    sections = focus.course.sectionsText(),
                    must = reason?.let { if (it.isEmpty()) "不得翘课" else "不得翘课 · $it" },
                    dateLine = dateLine,
                    sideBig = if (live != null) "正在上" else start,
                    sideSmall = when {
                        live != null -> "$end 下课"
                        offset == 0L -> "$end 下课"
                        offset <= 2L -> "${whenLabel(today, focus.date)}上课"
                        else -> "${Schedule.DAY_NAMES[focus.date.dayOfWeek.value]}上课"
                    },
                    rowsTitle = when {
                        rest.isEmpty() -> if (offset == 0L) "今天后面没有课了" else ""
                        offset == 0L -> "今天接下来"
                        else -> "${whenLabel(today, focus.date)}还有"
                    },
                    restCount = rest.size,
                    rows = rest.take(3).map { Row(hm(it.start), it.course.room.ifBlank { "未排地点" }, it.course.name) },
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
        }
    }
}
