package top.nyqking.kb

import java.time.Duration
import java.time.ZoneId
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * 新增 4 种小组件要显示的内容，全部是纯 Kotlin 计算，不碰 Android 类，方便单元测试。
 * 真正把它们画到桌面上的是 [WidgetUpdater]。
 */
object WidgetModels {

    /** 下一节课离现在不超过这么久时，用系统计时器每秒倒数；更久就只写“明天 08:00” */
    const val TICK_WINDOW_HOURS = 12L

    // ---- 6. 倒计时 ----

    data class Countdown(
        val kind: Kind,
        /** 小标签：距下课 / 距上课 / 下一节 */
        val label: String,
        /** 倒数到这个时刻；为 null 时显示 [staticText] */
        val targetAt: LocalDateTime?,
        val staticText: String,
        val title: String,
        val subtitle: String,
        /** 上课进度 0–1000，只有正在上课时有意义 */
        val progress: Int = 0,
        val must: Boolean = false,
    ) {
        enum class Kind { LIVE, NEXT, NONE }
    }

    fun countdown(s: Schedule?, now: LocalDateTime, zone: ZoneId = SCHOOL_ZONE): Countdown {
        if (s == null) return Countdown(
            kind = Countdown.Kind.NONE,
            label = "上理课表",
            targetAt = null,
            staticText = "未登录",
            title = "打开 App 登录一次",
            subtitle = "登录后这里会倒数到下一节课",
        )
        val live = s.liveAt(now)
        if (live != null) {
            val total = Duration.between(live.startAt, live.endAt).seconds.coerceAtLeast(1)
            val done = Duration.between(live.startAt, now).seconds.coerceIn(0, total)
            return Countdown(
                kind = Countdown.Kind.LIVE,
                label = "距下课",
                targetAt = live.endAt,
                staticText = "${hm(live.endInstant.atZone(zone).toLocalTime())} 下课",
                title = heroTitle(live.course),
                subtitle = heroSubtitle(live.course),
                progress = (done * 1000 / total).toInt(),
                must = s.mustReason(live) != null,
            )
        }
        val next = s.nextAfter(now) ?: return Countdown(
            kind = Countdown.Kind.NONE,
            label = "接下来",
            targetAt = null,
            staticText = "没有课了",
            title = if (s.isAfterTerm(now.toLocalDate())) "本学期已结束" else "后面没有排课",
            subtitle = "好好休息",
        )
        val must = s.mustReason(next) != null
        val localStart = next.startInstant.atZone(zone)
        val wait = Duration.between(now, next.startAt)
        val ticking = !wait.isNegative && wait.toHours() < TICK_WINDOW_HOURS
        return Countdown(
            kind = Countdown.Kind.NEXT,
            label = if (ticking) "距上课" else "下一节",
            targetAt = if (ticking) next.startAt else null,
            staticText = "${whenLabel(now.toInstant(SCHOOL_ZONE).atZone(zone).toLocalDate(), localStart.toLocalDate())} ${hm(localStart.toLocalTime())}",
            title = heroTitle(next.course),
            subtitle = heroSubtitle(next.course) + if (must) " · 不得翘课" else "",
            must = must,
        )
    }

    // ---- 7. 今日进度环 ----

    enum class SegState { DONE, LIVE, UPCOMING }

    data class Segment(val state: SegState, val must: Boolean, val fraction: Float = 0f)

    data class DayProgress(
        val segments: List<Segment>,
        val big: String,
        val small: String,
        val foot: String,
        val title: String,
        val accentLive: Boolean = false,
    ) {
        val total: Int get() = segments.size
        val done: Int get() = segments.count { it.state == SegState.DONE }
    }

    fun dayProgress(s: Schedule?, now: LocalDateTime, zone: ZoneId = SCHOOL_ZONE): DayProgress {
        val today = now.toInstant(SCHOOL_ZONE).atZone(zone).toLocalDate()
        val title = "${today.monthValue}月${today.dayOfMonth}日 ${Schedule.DAY_NAMES[today.dayOfWeek.value]}"
        if (s == null) return DayProgress(emptyList(), "—", "未登录", "打开 App 登录一次", "今日进度")
        val slots = s.slotsOn(today, zone)
        if (slots.isEmpty()) {
            val next = s.nextClassDay(today, zone)
            val foot = next?.let { (d, list) ->
                "下次上课 ${whenLabel(today, d)} ${hm(list.first().startInstant.atZone(zone).toLocalTime())}"
            } ?: if (s.isAfterTerm(now.toLocalDate())) "本学期的课已经上完了" else "近期没有排课"
            return DayProgress(emptyList(), "无课", "今天", foot, title)
        }
        val segments = slots.map { slot ->
            val must = s.mustReason(slot) != null
            when {
                !now.isBefore(slot.endAt) -> Segment(SegState.DONE, must, 1f)
                !now.isBefore(slot.startAt) -> {
                    val total = Duration.between(slot.startAt, slot.endAt).seconds.coerceAtLeast(1)
                    val done = Duration.between(slot.startAt, now).seconds.coerceIn(0, total)
                    Segment(SegState.LIVE, must, done.toFloat() / total)
                }
                else -> Segment(SegState.UPCOMING, must)
            }
        }
        val liveIndex = segments.indexOfFirst { it.state == SegState.LIVE }
        val doneCount = segments.count { it.state == SegState.DONE }
        val upcoming = slots.firstOrNull { now.isBefore(it.startAt) }
        val small = when {
            liveIndex >= 0 -> "正在上第 ${liveIndex + 1} 门"
            doneCount == slots.size -> "今天上完了"
            doneCount == 0 -> "还没开始"
            else -> "门已上完"
        }
        val foot = when {
            liveIndex >= 0 -> {
                val live = slots[liveIndex]
                "${hm(live.endInstant.atZone(zone).toLocalTime())} 下课 · ${roomOrName(live.course)}"
            }
            upcoming != null -> "下一节 ${hm(upcoming.startInstant.atZone(zone).toLocalTime())} · ${roomOrName(upcoming.course)}"
            else -> s.nextClassDay(today, zone)?.let { (d, list) ->
                "下次上课 ${whenLabel(today, d)} ${hm(list.first().startInstant.atZone(zone).toLocalTime())}"
            } ?: "今天的课都上完了"
        }
        return DayProgress(
            segments = segments,
            big = "$doneCount/${slots.size}",
            small = small,
            foot = foot,
            title = title,
            accentLive = liveIndex >= 0,
        )
    }

    // ---- 8. 考试倒计时 ----

    data class ExamRow(val date: String, val name: String)

    data class ExamCard(
        val empty: Boolean,
        val badge: String,
        val days: String = "",
        val unit: String = "",
        val name: String = "",
        val meta: String = "",
        val rows: List<ExamRow> = emptyList(),
        val note: String = "",
        val soon: Boolean = false,
    )

    fun examCard(s: Schedule?, now: LocalDateTime, zone: ZoneId = SCHOOL_ZONE): ExamCard {
        if (s == null) return ExamCard(empty = true, badge = "未登录", note = "登录后这里会显示考试安排")
        val upcoming = s.upcomingExams(now)
        val dated = upcoming.filter { it.startAt != null }
        val unpublished = upcoming.size - dated.size
        val first = dated.firstOrNull()
        if (first == null) {
            return if (unpublished > 0) ExamCard(
                empty = false,
                badge = "$unpublished 门待公布",
                days = "—",
                name = "考试时间还没公布",
                meta = "教务公布后会自动显示在这里",
            ) else ExamCard(empty = true, badge = "考试", note = "近期没有考试安排")
        }
        val today = now.toInstant(SCHOOL_ZONE).atZone(zone).toLocalDate()
        val localStart = first.startInstant!!.atZone(zone)
        val date = localStart.toLocalDate()
        val startAt = first.startAt!!
        val ongoing = !now.isBefore(startAt)
        val daysBetween = ChronoUnit.DAYS.between(today, date)
        val (days, unit) = when {
            ongoing -> "考试中" to ""
            daysBetween <= 0L -> "今天" to ""
            daysBetween == 1L -> "明天" to ""
            else -> "$daysBetween" to "天后"
        }
        val time = if (first.end != null) top.nyqking.kb.ui.clockRange(localStart.toInstant(), first.endInstant!!, zone)
        else hm(localStart.toLocalTime())
        val meta = listOf(
            "${date.monthValue}月${date.dayOfMonth}日 ${Schedule.DAY_NAMES[date.dayOfWeek.value]} $time",
            first.room.trim(),
            first.seat.trim().takeIf { it.isNotEmpty() }?.let { "座位 $it" }.orEmpty(),
        ).filter { it.isNotEmpty() }.joinToString(" · ")
        val rows = dated.drop(1).take(3).map { e ->
            val localDate = e.startInstant!!.atZone(zone).toLocalDate()
            ExamRow("${localDate.monthValue}/${localDate.dayOfMonth} ${Schedule.DAY_NAMES[localDate.dayOfWeek.value]}", e.name)
        }
        return ExamCard(
            empty = false,
            badge = if (unpublished > 0) "${dated.size} 场 · $unpublished 待公布" else "${dated.size} 场",
            days = days,
            unit = unit,
            name = first.name,
            meta = meta,
            rows = rows,
            soon = ongoing || daysBetween <= 3L,
        )
    }

    // ---- 9. 待办与日程 ----

    data class TaskRow(
        /** 作业的 id；日程为 null（日程不能在桌面打勾） */
        val taskId: String?,
        val title: String,
        val sub: String,
        val overdue: Boolean = false,
        val urgent: Boolean = false,
    )

    data class TaskList(val rows: List<TaskRow>, val total: Int, val badge: String)

    /** 今天还没结束的日程 + 一周内截止（含已过期）的未完成作业；过期的排最前 */
    fun taskList(items: List<AgendaItem>, now: LocalDateTime, max: Int): TaskList {
        val today = now.toLocalDate()
        val events = Agenda.eventsOn(items, today).filter { !it.endAt.isBefore(now) }
        val tasks = Agenda.openTasks(items, today.plusDays(7).atTime(LocalTime.MAX))
        data class Entry(val at: LocalDateTime, val overdue: Boolean, val row: TaskRow)
        val entries = events.map { o ->
            val time = o.item.end?.let { "${hm(o.item.start)}–${hm(it)}" } ?: hm(o.item.start)
            val live = !now.isBefore(o.startAt) && now.isBefore(o.endAt)
            val sub = listOf(if (live) "进行中 · $time" else "今天 $time", o.item.place.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
            Entry(o.startAt, false, TaskRow(null, o.item.title, sub, urgent = live))
        } + tasks.map { t ->
            val overdue = t.dueAt.isBefore(now)
            val due = when {
                overdue -> "已过期 · ${t.date.monthValue}月${t.date.dayOfMonth}日 ${hm(t.start)}"
                t.date == today -> "今天 ${hm(t.start)} 截止"
                t.date == today.plusDays(1) -> "明天 ${hm(t.start)} 截止"
                else -> "${t.date.monthValue}月${t.date.dayOfMonth}日 ${Schedule.DAY_NAMES[t.date.dayOfWeek.value]} 截止"
            }
            val sub = listOf(due, t.course.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
            val urgent = !overdue && Duration.between(now, t.dueAt).toHours() < 24
            Entry(t.dueAt, overdue, TaskRow(t.id, t.title, sub, overdue = overdue, urgent = urgent))
        }
        val sorted = entries.sortedWith(compareBy<Entry>({ !it.overdue }, { it.at })).map { it.row }
        val openTasks = tasks.size
        val badge = when {
            sorted.isEmpty() -> "全部完成"
            openTasks == 0 -> "${events.size} 个日程"
            events.isEmpty() -> "$openTasks 项待办"
            else -> "$openTasks 项待办 · ${events.size} 个日程"
        }
        return TaskList(sorted.take(max), sorted.size, badge)
    }

    // ---- 公共小工具 ----

    internal fun validRoom(room: String): Boolean {
        val t = room.trim()
        return t.isNotEmpty() && !t.startsWith("未排")
    }

    private fun heroTitle(c: Schedule.Course) = if (validRoom(c.room)) c.room else c.name
    private fun heroSubtitle(c: Schedule.Course) = if (validRoom(c.room)) c.name else c.room.ifBlank { "未排地点" }
    private fun roomOrName(c: Schedule.Course) = if (validRoom(c.room)) c.room else c.name

    internal fun hm(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)

    internal fun whenLabel(today: LocalDate, d: LocalDate) = when (ChronoUnit.DAYS.between(today, d)) {
        0L -> "今天"
        1L -> "明天"
        2L -> "后天"
        else -> "${d.monthValue}月${d.dayOfMonth}日"
    }
}
