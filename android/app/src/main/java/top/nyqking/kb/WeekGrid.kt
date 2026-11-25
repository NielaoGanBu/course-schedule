package top.nyqking.kb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** 节次与星期定位由布局计算，每个课程块仍是可以聚焦、点击的原生按钮。 */
internal class WeekGrid(
    context: Context,
    schedule: Schedule,
    week: Int,
    now: LocalDateTime,
    onCourse: (Schedule.Course) -> Unit,
) : ViewGroup(context) {
    private data class PeriodRow(val number: Int, val period: Schedule.Period, val top: Int, val bottom: Int)
    private data class Tile(val course: Schedule.Course, val lane: Int, val laneCount: Int)
    private data class Cell(val view: View, val day: Int, val top: Int, val bottom: Int, val tile: Tile? = null) {
        val frame = Rect()
    }

    private val days = schedule.daysPerWeek
    private val timeWidth = context.dp(44)
    private val fontScale = resources.configuration.fontScale.coerceAtLeast(1f)
    private val headerHeight = context.dp((48 * fontScale).roundToInt())
    private val rowHeight = context.dp((58 * fontScale).roundToInt())
    private val gridLine = Paint().apply { color = context.getColor(R.color.app_divider); strokeWidth = context.dp(1).toFloat() }
    private val tint = Paint().apply { color = context.getColor(R.color.app_primary_container) }
    private val currentLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.app_accent)
        strokeWidth = context.dp(2).toFloat()
    }
    private val cells = mutableListOf<Cell>()
    private val rows: List<PeriodRow>
    private val gridHeight: Int
    private val minimumDayWidth: Int
    private val todayColumn = now.dayOfWeek.value.takeIf { it <= days && schedule.weekOf(now.toLocalDate()) == week }
    private val nowPosition: Float?

    init {
        setWillNotDraw(false)
        background = context.shape(R.color.app_surface, outline = R.color.app_outline)
        clipToOutline = true

        var y = headerHeight
        var previous: Schedule.Period? = null
        rows = schedule.periodList().map { (number, period) ->
            val gap = previous?.let { ChronoUnit.MINUTES.between(it.end, period.start) } ?: 0
            if (gap >= 30) y += context.dp(14)
            PeriodRow(number, period, y, y + rowHeight).also {
                y += rowHeight
                previous = period
            }
        }
        gridHeight = y
        nowPosition = todayColumn?.let { yAt(now.toLocalTime()) }

        cell(context.label("节次", 10, R.color.app_muted).centered(), day = 0, top = 0, bottom = headerHeight)
        for (day in 1..days) {
            val name = Schedule.DAY_NAMES[day]
            val date = schedule.dateOf(week, day)
            val heading = date?.let { "${it.dayOfMonth}\n$name" } ?: name
            val color = if (day == todayColumn) R.color.app_accent else R.color.app_text
            cell(context.label(heading, 12, color, medium = true).centered().apply {
                contentDescription = if (date == null) name else "${date.displayDate()} $name"
            }, day, 0, headerHeight)
        }
        for (row in rows) {
            cell(context.label("${row.number}\n${row.period.start.displayTime()}", 10, R.color.app_muted).centered(), 0, row.top, row.bottom)
        }

        val tiles = schedule.coursesIn(week).groupBy { it.day }.values.flatMap(::placeDay)
        minimumDayWidth = context.dp(maxOf(57, (tiles.maxOfOrNull { it.laneCount } ?: 1) * 54))
        val rowsByNumber = rows.associateBy { it.number }
        val next = schedule.nextAfter(now)?.takeIf { it.week == week && it.date == now.toLocalDate() }?.course
        for (tile in tiles) {
            val course = tile.course
            val start = rowsByNumber.getValue(course.startSection)
            val end = rowsByNumber.getValue(course.endSection)
            val live = course.day == todayColumn && now.toLocalTime() >= start.period.start && now.toLocalTime() < end.period.end
            val done = schedule.dateOf(week, course.day)?.atTime(end.period.end)?.let { now >= it } ?: false
            val marked = schedule.markFor(course, week) != null
            val button = courseButton(course, live, done, course == next, marked) { onCourse(course) }
            cell(button, course.day, start.top, end.bottom, tile)
        }
    }

    private fun cell(view: View, day: Int, top: Int, bottom: Int, tile: Tile? = null) {
        cells += Cell(view, day, top, bottom, tile)
        addView(view)
    }

    private fun TextView.centered() = apply { gravity = Gravity.CENTER }

    private fun placeDay(courses: List<Schedule.Course>): List<Tile> {
        val tiles = mutableListOf<Tile>()
        val group = mutableListOf<Pair<Schedule.Course, Int>>()
        val lanes = mutableListOf<Int>()
        var lastSection = 0
        fun finishGroup() {
            val count = lanes.size
            for ((course, lane) in group) tiles += Tile(course, lane, count)
            group.clear()
            lanes.clear()
            lastSection = 0
        }
        for (course in courses.sortedBy { it.startSection }) {
            if (course.startSection > lastSection) finishGroup()
            val lane = lanes.indexOfFirst { it < course.startSection }.takeIf { it >= 0 } ?: lanes.size
            if (lane == lanes.size) lanes += course.endSection else lanes[lane] = course.endSection
            group += course to lane
            lastSection = maxOf(lastSection, course.endSection)
        }
        finishGroup()
        return tiles
    }

    private fun courseButton(course: Schedule.Course, live: Boolean, done: Boolean, next: Boolean, marked: Boolean, onClick: () -> Unit): Button {
        val fill = when {
            live -> R.color.app_primary
            next -> R.color.app_primary_container
            else -> R.color.app_surface_variant
        }
        val ink = when {
            live -> R.color.app_on_primary
            done -> R.color.app_muted
            else -> R.color.app_text
        }
        val border = when {
            marked -> R.color.app_error
            next -> R.color.app_accent
            else -> null
        }
        return context.action(course.name, onClick = onClick).apply {
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            textSize = 12f
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            includeFontPadding = false
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            background = context.ripple(fill, radius = 7, outline = border)
            setPadding(context.dp(5), context.dp(3), context.dp(5), context.dp(3))
            setTextColor(context.getColor(ink))
            text = SpannableStringBuilder(course.name).apply {
                if (course.room.isNotBlank()) {
                    append('\n')
                    val from = length
                    append(course.room)
                    setSpan(RelativeSizeSpan(.87f), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val roomColor = if (live) R.color.app_on_primary else R.color.app_muted
                    setSpan(ForegroundColorSpan(context.getColor(roomColor)), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            contentDescription = listOf(
                Schedule.DAY_NAMES[course.day], course.displaySections(), course.name, course.room,
                "不得翘课".takeIf { marked }.orEmpty(),
            ).filter { it.isNotBlank() }.joinToString("，")
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveSize(timeWidth + days * minimumDayWidth, widthMeasureSpec)
        setMeasuredDimension(width, resolveSize(gridHeight, heightMeasureSpec))
        val space = context.dp(3)
        for (cell in cells) {
            val tile = cell.tile
            val left = if (cell.day == 0) 0 else columnEdge(cell.day - 1, width)
            val right = columnEdge(cell.day, width)
            val laneWidth = right - left
            if (tile == null) cell.frame.set(left, cell.top, right, cell.bottom)
            else cell.frame.set(
                left + laneWidth * tile.lane / tile.laneCount + space,
                cell.top + space,
                left + laneWidth * (tile.lane + 1) / tile.laneCount - space,
                cell.bottom - space,
            )
            cell.view.measure(exact(cell.frame.width()), exact(cell.frame.height()))
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (cell in cells) {
            val frame = cell.frame
            cell.view.layout(frame.left, frame.top, frame.right, frame.bottom)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        todayColumn?.let { canvas.drawRect(columnEdge(it - 1).toFloat(), 0f, columnEdge(it).toFloat(), height.toFloat(), tint) }
        for (day in 0 until days) {
            val x = columnEdge(day).toFloat()
            canvas.drawLine(x, 0f, x, height.toFloat(), gridLine)
        }
        for (row in rows) {
            canvas.drawLine(0f, row.top.toFloat(), width.toFloat(), row.top.toFloat(), gridLine)
            if (row.bottom < height) canvas.drawLine(0f, row.bottom.toFloat(), width.toFloat(), row.bottom.toFloat(), gridLine)
        }
        if (todayColumn != null && nowPosition != null) {
            canvas.drawLine(columnEdge(todayColumn - 1).toFloat(), nowPosition, columnEdge(todayColumn).toFloat(), nowPosition, currentLine)
        }
    }

    private fun columnEdge(day: Int, measured: Int = width) = timeWidth + (measured - timeWidth) * day / days
    private fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), MeasureSpec.EXACTLY)

    private fun yAt(time: LocalTime): Float? {
        if (rows.isEmpty() || time < rows.first().period.start || time > rows.last().period.end) return null
        val row = rows.firstOrNull { time <= it.period.end } ?: return null
        if (time < row.period.start) return row.top.toFloat()
        val duration = (row.period.end.toSecondOfDay() - row.period.start.toSecondOfDay()).coerceAtLeast(1)
        return row.top + (row.bottom - row.top) * (time.toSecondOfDay() - row.period.start.toSecondOfDay()).toFloat() / duration
    }
}
