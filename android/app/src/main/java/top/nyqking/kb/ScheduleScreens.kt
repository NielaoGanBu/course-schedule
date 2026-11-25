package top.nyqking.kb

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val hoursMinutes = DateTimeFormatter.ofPattern("HH:mm")
internal fun LocalTime.displayTime(): String = format(hoursMinutes)
internal fun LocalDate.displayDate(): String = "${monthValue}月${dayOfMonth}日"
internal fun Schedule.Course.displaySections(): String =
    if (startSection == endSection) "第 $startSection 节" else "第 $startSection–$endSection 节"

internal class ScheduleScreens(private val context: Context, private val openCourse: (Schedule.Course, Int) -> Unit) {
    fun today(schedule: Schedule, now: LocalDateTime): LinearLayout = with(context) {
        val date = now.toLocalDate()
        val currentWeek = schedule.weekOf(date)
        val sessions = schedule.slotsOn(date)
        val current = schedule.liveAt(now)
        val next = schedule.nextAfter(now)
        val column = pageColumn()
        column.section("${date.displayDate()}  ${Schedule.DAY_NAMES[date.dayOfWeek.value]}", space = 2, size = 28)
        val summary = when {
            currentWeek == null -> "学期日期暂未同步，仍可查看周课表"
            currentWeek < 1 -> "学期尚未开始"
            currentWeek > schedule.maxWeek -> "本学期课表已结束"
            else -> "第 $currentWeek 周 · 今天 ${sessions.size} 次课"
        }
        column.append(label(summary, 14, R.color.app_muted), 4)
        column.append(nowCard(schedule, current ?: next, current != null, now, sessions), 18)

        column.section("今天的课", 24)
        if (sessions.isEmpty()) column.append(label("今天没有安排课程。", 14, R.color.app_muted), 10)
        else column.append(dayList(schedule, sessions, now), 8)

        val later = schedule.nextAfter(date.plusDays(1).atStartOfDay().minusNanos(1))
        if (later != null) {
            val nextDate = later.date
            column.section("${nextDate.displayDate()}  ${Schedule.DAY_NAMES[nextDate.dayOfWeek.value]}", 24)
            column.append(dayList(schedule, schedule.slotsOn(nextDate), now), 8)
        }
        column
    }

    private fun nowCard(
        schedule: Schedule,
        focus: Schedule.Slot?,
        live: Boolean,
        now: LocalDateTime,
        today: List<Schedule.Slot>,
    ): View = with(context) {
        val card = if (focus == null) column() else CourseCard(this)
        card.background = if (focus == null) shape(R.color.app_surface, outline = R.color.app_outline)
        else ripple(R.color.app_surface, outline = R.color.app_outline)
        card.setPadding(dp(18), dp(14), dp(18), dp(12))
        val date = now.toLocalDate()
        val status = when {
            live -> "正在上课"
            focus == null -> "接下来"
            else -> "下一节课"
        }
        card.append(label(status, 13, if (focus == null) R.color.app_muted else R.color.app_accent, medium = true))
        if (focus == null) {
            card.append(label(if (schedule.weekOf(date) == null) "上课日期待同步" else "没有待上的课", 24, medium = true), 3)
        } else {
            val course = focus.course
            val room = course.room.ifBlank { course.name }
            card.append(label(room, 32, medium = true), 3)
            if (course.room.isNotBlank()) card.append(label(course.name, 16, medium = true), 2)
            val datePrefix = if (focus.date == date) "" else "${focus.date.displayDate()} · "
            val timing = "$datePrefix${focus.start.displayTime()}–${focus.end.displayTime()} · ${course.displaySections()}"
            card.append(label(timing, 13, R.color.app_muted), 3)
            val minutes = Duration.between(now, if (live) focus.endAt else focus.startAt).toMinutes()
            val remaining = if (minutes in 0..180) {
                val count = if (minutes == 0L) "不到 1 分钟" else "$minutes 分钟"
                "$count${if (live) "后下课" else "后上课"}"
            } else ""
            if (remaining.isNotEmpty()) card.append(label(remaining, 13, R.color.app_accent, medium = true), 4)
            val mark = schedule.mustReason(focus)?.let { if (it.isBlank()) "不得翘课" else "不得翘课 · $it" }
            if (mark != null) card.append(label(mark, 13, R.color.app_error, medium = true), 4)
            (card as CourseCard).open(
                listOf(status, course.name, course.room, timing, remaining, mark.orEmpty()),
            ) { openCourse(course, focus.week) }
        }
        val day = focus?.date ?: date
        val spec = Ruler.Spec(
            schedule.periodList(), if (day == date) today else schedule.slotsOn(day), focus,
            focus?.let { schedule.mustReason(it) != null } ?: false, now.toLocalTime().takeIf { day == date },
        )
        card.divider(12)
        val ruler = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                val width = right - left
                if (width != oldRight - oldLeft && width > 0) {
                    setImageBitmap(Ruler.draw(context, spec, width / resources.displayMetrics.density, inApp = true))
                }
            }
        }
        card.addView(ruler, LinearLayout.LayoutParams(MATCH_PARENT, dp(34)).apply { topMargin = dp(6) })
        card
    }

    private fun dayList(schedule: Schedule, slots: List<Schedule.Slot>, now: LocalDateTime) = with(context) {
        column().apply {
            background = shape(R.color.app_surface, outline = R.color.app_outline)
            for ((index, slot) in slots.withIndex()) {
                if (index > 0) divider()
                val course = slot.course
                val ink = if (now >= slot.endAt) R.color.app_muted else R.color.app_text
                val mark = schedule.mustReason(slot)?.let { if (it.isBlank()) "不得翘课" else "不得翘课 · $it" }
                append(CourseCard(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(56)
                    background = ripple(radius = 12)
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                    val time = "${slot.start.displayTime()}\n${slot.end.displayTime()}"
                    addView(label(time, 12, R.color.app_muted), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(14) })
                    val courseInfo = column().apply {
                        append(label(course.name, 15, ink, medium = true))
                        append(label(course.room.ifBlank { "未排地点" }, 13, R.color.app_muted), 2)
                        if (mark != null) append(label(mark, 12, R.color.app_error), 2)
                    }
                    addView(courseInfo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    open(listOf(course.name, course.room, time.replace('\n', '–'), mark.orEmpty())) { openCourse(course, slot.week) }
                })
            }
        }
    }

    fun week(schedule: Schedule, week: Int, now: LocalDateTime, change: (Int) -> Unit): Pair<LinearLayout, HorizontalScrollView> = with(context) {
        val page = pageColumn()
        val active = schedule.weekOf(now.toLocalDate()) == week
        val weekTitle = if (active) "第 $week 周 · 本周" else "第 $week 周"
        val first = schedule.dateOf(week, 1)
        val last = schedule.dateOf(week, schedule.daysPerWeek)
        val courses = schedule.coursesIn(week)
        page.section(weekTitle, 2, 28)
        val count = "${courses.size} 次课"
        val summary = if (first != null && last != null) "${first.displayDate()}–${last.displayDate()} · $count" else count
        page.append(label(summary, 14, R.color.app_muted), 4)

        val controls = row().apply {
            addView(iconButton(R.drawable.ic_app_back, "上一周") { change(week - 1) }.apply { isEnabled = week > 1; alpha = if (isEnabled) 1f else .35f })
            addView(action("回到本周", ButtonTone.TONAL) { change(schedule.currentDisplayWeek(now.toLocalDate())) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            })
            addView(iconButton(R.drawable.ic_app_back, "下一周") { change(week + 1) }.apply {
                rotation = 180f
                isEnabled = week < schedule.maxWeek
                alpha = if (isEnabled) 1f else .35f
            })
        }
        page.append(controls, 12)
        val gridScroll = HorizontalScrollView(this).apply {
            isFillViewport = true
            addView(WeekGrid(context, schedule, week, now) { openCourse(it, week) }, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        page.append(gridScroll, 10)
        val absent = schedule.courses.filter { week !in it.weeks }.map { it.name }.distinct()
        if (absent.isNotEmpty()) page.append(label("本周不上 · ${absent.joinToString("、")}", 13, R.color.app_muted), 12)
        if (schedule.extra.isNotEmpty()) page.append(label("没有固定时间 · ${schedule.extra.joinToString("、")}", 13, R.color.app_muted), 8)
        page to gridScroll
    }

    fun detail(schedule: Schedule, course: Schedule.Course, week: Int, edit: () -> Unit, clear: () -> Unit): LinearLayout = with(context) {
        val page = pageColumn(maxWidth = 620)
        page.section(course.name, 2, 27)
        val start = schedule.period(course.startSection).start.displayTime()
        val end = schedule.period(course.endSection).end.displayTime()
        val date = schedule.dateOf(week, course.day)?.displayDate()?.let { "$it · " }.orEmpty()
        page.append(label("$date${Schedule.DAY_NAMES[course.day]} · ${course.displaySections()} · $start–$end", 14, R.color.app_muted), 6)
        val mark = schedule.markFor(course, week)
        if (mark == null) page.append(action("设为不得翘课", ButtonTone.OUTLINE, edit), 16, WRAP_CONTENT)
        else page.append(column().apply {
            background = shape(R.color.app_error_container)
            setPadding(dp(14), dp(10), dp(14), dp(4))
            val scope = if (mark.single) "只这一节" else "这门课每一节"
            append(label("不得翘课 · $scope", 15, R.color.app_error, medium = true))
            if (mark.reason.isNotBlank()) append(label(mark.reason, 14, R.color.app_error), 3)
            append(row().apply {
                addView(action("修改", onClick = edit))
                addView(action("取消标记", onClick = clear), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
            }, 4)
        }, 16)

        page.section("课程信息", 24)
        val fields = listOf(
            "地点" to listOf(course.room, course.campus).filter { it.isNotBlank() }.joinToString(" · "),
            "教师" to course.teacher.replace(',', '、').replace('，', '、'),
            "学分" to course.credit,
            "考核" to course.assessment,
            "教学班" to course.classGroup,
        )
        for ((title, value) in fields) {
            page.append(row().apply {
                gravity = Gravity.TOP
                addView(label(title, 14, R.color.app_muted), LinearLayout.LayoutParams(dp(74), WRAP_CONTENT))
                addView(label(value.ifBlank { "—" }, 14), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }, 10)
        }

        page.section("上课周次", 24)
        page.append(label(course.weeksText.ifBlank { "共 ${course.weeks.size} 周" }, 14, R.color.app_muted), 4)
        val currentWeek = schedule.weekOf(LocalDate.now())
        val columns = (resources.configuration.screenWidthDp / 45).coerceIn(4, 10)
        for (weeks in (1..schedule.maxWeek).chunked(columns)) {
            page.append(row().apply {
                for (number in weeks) {
                    val hasClass = number in course.weeks
                    val current = number == currentWeek
                    val ink = if (current) R.color.app_on_primary else if (hasClass) R.color.app_text else R.color.app_muted
                    val fill = if (current) R.color.app_primary else if (hasClass) R.color.app_surface_variant else R.color.app_background
                    val chip = label(number.toString(), 13, ink, medium = hasClass).apply {
                        gravity = Gravity.CENTER
                        minimumHeight = dp(32)
                        background = shape(fill, radius = 7)
                        contentDescription = "第 $number 周，${if (hasClass) "上课" else "不上课"}${if (current) "，本周" else ""}"
                    }
                    addView(chip, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
                }
                repeat(columns - weeks.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(4) }) }
            }, 6)
        }
        page
    }

    private class CourseCard(context: Context) : LinearLayout(context) {
        init { orientation = VERTICAL }

        fun open(values: List<String>, onClick: () -> Unit) {
            isFocusable = true
            contentDescription = values.filter { it.isNotBlank() }.joinToString("，")
            for (i in 0 until childCount) getChildAt(i).importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setOnClickListener { onClick() }
        }

        override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
    }
}
