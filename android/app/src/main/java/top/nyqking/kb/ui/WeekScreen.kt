package top.nyqking.kb.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.nyqking.kb.Schedule
import top.nyqking.kb.ScheduleStore
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private data class GridPeriodRow(
    val number: Int,
    val period: Schedule.Period,
    val topDp: Float,
    val bottomDp: Float,
)

private data class BreakBand(
    val label: String,
    val topDp: Float,
    val heightDp: Float,
)

private data class PlacedTile(
    val course: Schedule.Course,
    val lane: Int,
    val laneCount: Int,
)

@Composable
fun WeekScreen(
    saved: ScheduleStore.Saved,
    week: Int,
    now: LocalDateTime,
    onChangeWeek: (Int) -> Unit,
    onOpenCourse: (Schedule.Course, Int) -> Unit,
) {
    val colors = LocalKbColors.current
    val schedule = saved.schedule
    val today = now.toLocalDate()
    val currentWeek = schedule.weekOf(today)
    val defaultWeek = schedule.currentDisplayWeek(today)
    val days = schedule.daysPerWeek
    val firstDate = schedule.dateOf(week, 1)
    val lastDate = schedule.dateOf(week, days)
    val weekCourses = remember(schedule, week) { schedule.coursesIn(week) }

    val weekTag = when {
        currentWeek != null && week == currentWeek -> "本周"
        currentWeek != null && week == currentWeek + 1 -> "下周"
        currentWeek != null && week == currentWeek - 1 -> "上周"
        else -> null
    }

    val rangeSummary = buildString {
        if (firstDate != null && lastDate != null) {
            append("${firstDate.md()} – ${lastDate.md()} · ")
        }
        append("${weekCourses.size} 次课")
    }

    val verticalScroll = rememberScrollState()

    Box(modifier = Modifier.fillMaxSize()) {
        ElasticOverscrollBox(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(verticalScroll)
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp),
            ) {
                Spacer(Modifier.height(14.dp))

                // 紧凑高级的周课表顶栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "第 $week 周",
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                                color = colors.text,
                                style = TabNumStyle,
                            )
                            if (weekTag != null) {
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (weekTag == "本周") colors.accentSoft else colors.surfaceSubtle)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = weekTag,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (weekTag == "本周") colors.accent else colors.muted,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = rangeSummary,
                            fontSize = 12.5.sp,
                            color = colors.muted,
                            style = TabNumStyle,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AnimatedVisibility(
                            visible = currentWeek != null && week != defaultWeek,
                            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.85f, animationSpec = spring(0.65f, 400f)),
                            exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.85f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.accentSoft)
                                    .bouncyClick(pressedScale = 0.90f) { onChangeWeek(defaultWeek) }
                                    .padding(horizontal = 11.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "本周",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accent,
                                )
                            }
                        }

                        PagerIconButton(
                            left = true,
                            enabled = week > 1,
                            onClick = { onChangeWeek((week - 1).coerceAtLeast(1)) },
                        )
                        PagerIconButton(
                            left = false,
                            enabled = week < schedule.maxWeek,
                            onClick = { onChangeWeek((week + 1).coerceAtMost(schedule.maxWeek)) },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 方向感翻周动画
                AnimatedContent(
                    targetState = week,
                    transitionSpec = {
                        val forward = targetState > initialState
                        (slideInHorizontally(spring(dampingRatio = 0.78f, stiffness = 400f)) { if (forward) it / 5 else -it / 5 } +
                            fadeIn(tween(200))) togetherWith
                            (slideOutHorizontally(tween(170)) { if (forward) -it / 6 else it / 6 } + fadeOut(tween(150)))
                    },
                    label = "weekFlip",
                ) { shownWeek ->
                    WeekGridCard(
                        schedule = schedule,
                        week = shownWeek,
                        now = now,
                        onOpenCourse = { onOpenCourse(it, shownWeek) },
                    )
                }

                val absent = remember(schedule, week) {
                    schedule.courses
                        .filter { week !in it.weeks }
                        .distinctBy { it.name }
                }
                if (absent.isNotEmpty() || schedule.extra.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (absent.isNotEmpty()) {
                            val text = absent.joinToString("、") { c ->
                                val w = formatWeeksText(c.weeksText)
                                if (w.isNotBlank()) "${c.name}（$w）" else c.name
                            }
                            Text(
                                text = "本周不上：$text",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.muted,
                            )
                        }
                        if (schedule.extra.isNotEmpty()) {
                            Text(
                                text = "没有固定时间：${schedule.extra.joinToString("、")}",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.muted,
                            )
                        }
                    }
                }

                saved.savedAt?.atZone(ZoneId.systemDefault())?.let { zdt ->
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "更新于 ${zdt.toLocalDate().md()} ${zdt.toLocalTime().hm()}",
                        fontSize = 11.5.sp,
                        color = colors.muted.copy(alpha = 0.72f),
                        style = TabNumStyle,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }

                Spacer(Modifier.height(96.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        0f to colors.bg.copy(alpha = 0.95f),
                        0.7f to colors.bg.copy(alpha = 0.72f),
                        1f to Color.Transparent,
                    ),
                )
                .statusBarsPadding()
                .height(14.dp),
        )
    }
}

@Composable
private fun PagerIconButton(left: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = LocalKbColors.current
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .alpha(if (enabled) 1f else 0.35f)
            .bouncyClick(enabled = enabled, pressedScale = 0.86f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        IconChevron(left = left, color = colors.text, size = 14.dp)
    }
}

@Composable
private fun WeekGridCard(
    schedule: Schedule,
    week: Int,
    now: LocalDateTime,
    onOpenCourse: (Schedule.Course) -> Unit,
) {
    val colors = LocalKbColors.current
    val days = schedule.daysPerWeek
    val today = now.toLocalDate()
    val todayColumn = now.dayOfWeek.value.takeIf { it <= days && schedule.weekOf(today) == week }

    val headerHeightDp = 46f
    val rowHeightDp = 50f
    val breakHeightDp = 18f
    val timeRailWidthDp = 36f

    val (rows, breaks, totalHeightDp) = remember(schedule) {
        val periodRows = mutableListOf<GridPeriodRow>()
        val breakBands = mutableListOf<BreakBand>()
        var y = headerHeightDp
        var prev: Schedule.Period? = null
        for ((num, period) in schedule.periodList()) {
            val gap = prev?.let { ChronoUnit.MINUTES.between(it.end, period.start) } ?: 0L
            if (gap >= 30L) {
                val lbl = if (period.start.hour < 15) "午休" else "晚饭"
                breakBands += BreakBand(lbl, y, breakHeightDp)
                y += breakHeightDp
            }
            periodRows += GridPeriodRow(num, period, y, y + rowHeightDp)
            y += rowHeightDp
            prev = period
        }
        Triple(periodRows, breakBands, y)
    }

    val tiles = remember(schedule, week) {
        schedule.coursesIn(week).groupBy { it.day }.values.flatMap(::layoutDayLanes)
    }
    val rowsByNum = remember(rows) { rows.associateBy { it.number } }
    val nextTodayCourse = remember(schedule, week, now) {
        schedule.nextAfter(now)?.takeIf { it.week == week && it.date == today }?.course
    }
    val nowLineDp = remember(rows, todayColumn, now) {
        if (todayColumn == null) null else yAtTime(rows, now.toLocalTime())
    }

    val shape = RoundedCornerShape(20.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.border, shape),
    ) {
        val maxLanes = (tiles.maxOfOrNull { it.laneCount } ?: 1)
        val minColWidth = maxOf(54f, maxLanes * 48f)
        val availablePerDay = (maxWidth.value - timeRailWidthDp) / days
        val needsScroll = availablePerDay < minColWidth
        val colWidthDp = if (needsScroll) minColWidth else availablePerDay
        val gridWidthDp = timeRailWidthDp + colWidthDp * days

        val hScroll = rememberScrollState()

        Box(
            modifier = Modifier
                .then(if (needsScroll) Modifier.horizontalScroll(hScroll) else Modifier)
                .width(gridWidthDp.dp)
                .height(totalHeightDp.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val railPx = timeRailWidthDp.dp.toPx()
                val colPx = colWidthDp.dp.toPx()
                val headerPx = headerHeightDp.dp.toPx()
                val stroke = 0.75.dp.toPx()

                if (todayColumn != null) {
                    val left = railPx + (todayColumn - 1) * colPx
                    drawRect(
                        color = colors.accentSoft.copy(alpha = if (colors.dark) 0.45f else 0.55f),
                        topLeft = Offset(left, 0f),
                        size = androidx.compose.ui.geometry.Size(colPx, size.height),
                    )
                    drawRect(
                        color = colors.accent,
                        topLeft = Offset(left, headerPx - 2.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(colPx, 2.dp.toPx()),
                    )
                }

                drawLine(
                    color = colors.border,
                    start = Offset(0f, headerPx),
                    end = Offset(size.width, headerPx),
                    strokeWidth = 1.dp.toPx(),
                )

                for (d in 0 until days) {
                    val x = railPx + d * colPx
                    drawLine(
                        color = colors.divider,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = stroke,
                    )
                }

                for (r in rows) {
                    val topPx = r.topDp.dp.toPx()
                    drawLine(
                        color = colors.divider,
                        start = Offset(0f, topPx),
                        end = Offset(size.width, topPx),
                        strokeWidth = stroke,
                    )
                }

                val hatchColor = if (colors.dark) Color.White.copy(alpha = 0.07f) else Color(0xFF0E121B).copy(alpha = 0.055f)
                val step = 7.dp.toPx()
                for (b in breaks) {
                    val bTop = b.topDp.dp.toPx()
                    val bH = b.heightDp.dp.toPx()
                    val bBot = bTop + bH
                    drawLine(colors.divider, Offset(0f, bTop), Offset(size.width, bTop), strokeWidth = stroke)
                    var sx = -bH
                    while (sx < size.width + bH) {
                        val x1 = sx.coerceIn(0f, size.width)
                        val y1 = bBot - (x1 - sx)
                        val x2 = (sx + bH).coerceIn(0f, size.width)
                        val y2 = bBot - (x2 - sx)
                        if (x2 > x1) {
                            drawLine(hatchColor, Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.dp.toPx())
                        }
                        sx += step
                    }
                }
            }

            for (d in 1..days) {
                val date = schedule.dateOf(week, d)
                val isToday = d == todayColumn
                Column(
                    modifier = Modifier
                        .offset(x = (timeRailWidthDp + (d - 1) * colWidthDp).dp, y = 0.dp)
                        .width(colWidthDp.dp)
                        .height(headerHeightDp.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = date?.dayOfMonth?.toString() ?: Schedule.DAY_NAMES[d].takeLast(1),
                        fontSize = 13.5.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = if (isToday) colors.accent else colors.text,
                        style = TabNumStyle,
                    )
                    Text(
                        text = Schedule.DAY_NAMES[d],
                        fontSize = 10.5.sp,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isToday) colors.accent else colors.muted,
                    )
                }
            }

            for (r in rows) {
                Column(
                    modifier = Modifier
                        .offset(x = 0.dp, y = r.topDp.dp)
                        .width(timeRailWidthDp.dp)
                        .height(rowHeightDp.dp)
                        .padding(top = 4.dp, end = 4.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = r.number.toString(),
                        fontSize = 11.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = colors.text,
                        style = TabNumStyle,
                    )
                    Text(
                        text = r.period.start.hm(),
                        fontSize = 8.5.sp,
                        lineHeight = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.muted,
                        style = TabNumStyle,
                    )
                }
            }
            for (b in breaks) {
                Box(
                    modifier = Modifier
                        .offset(x = 0.dp, y = b.topDp.dp)
                        .width(gridWidthDp.dp)
                        .height(b.heightDp.dp)
                        .padding(end = 6.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        text = b.label,
                        fontSize = 9.5.sp,
                        color = colors.muted,
                        modifier = Modifier
                            .background(colors.surface.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp),
                    )
                }
            }

            for (tile in tiles) {
                val course = tile.course
                val startRow = rowsByNum[course.startSection] ?: continue
                val endRow = rowsByNum[course.endSection] ?: continue
                val isLive = course.day == todayColumn &&
                    !now.toLocalTime().isBefore(startRow.period.start) &&
                    now.toLocalTime().isBefore(endRow.period.end)
                val isDone = schedule.dateOf(week, course.day)
                    ?.atTime(endRow.period.end)
                    ?.let { !now.isBefore(it) } ?: false
                val isNext = !isLive && course == nextTodayCourse
                val isMust = schedule.markFor(course, week) != null

                val pad = 2.dp
                val laneW = colWidthDp / tile.laneCount
                val leftDp = timeRailWidthDp + (course.day - 1) * colWidthDp + laneW * tile.lane
                val blockHeight = (endRow.bottomDp - startRow.topDp).dp - pad * 2
                val blockWidth = laneW.dp - pad * 2

                WeekCourseBlock(
                    course = course,
                    narrow = colWidthDp < 78f || tile.laneCount > 1,
                    isLive = isLive,
                    isNext = isNext,
                    isDone = isDone,
                    isMust = isMust,
                    modifier = Modifier
                        .offset(x = leftDp.dp + pad, y = startRow.topDp.dp + pad)
                        .width(blockWidth)
                        .height(blockHeight),
                    onClick = { onOpenCourse(course) },
                )
            }

            if (todayColumn != null && nowLineDp != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val yPx = nowLineDp.dp.toPx()
                    val railPx = timeRailWidthDp.dp.toPx()
                    val colPx = colWidthDp.dp.toPx()
                    val todayLeft = railPx + (todayColumn - 1) * colPx
                    val todayRight = todayLeft + colPx

                    drawLine(
                        color = colors.accent.copy(alpha = 0.28f),
                        start = Offset(railPx, yPx),
                        end = Offset(size.width, yPx),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawLine(
                        color = colors.accent,
                        start = Offset(todayLeft, yPx),
                        end = Offset(todayRight, yPx),
                        strokeWidth = 2.dp.toPx(),
                    )
                    val dotPos = Offset(todayLeft, yPx)
                    drawCircle(color = colors.surface, radius = 4.5.dp.toPx(), center = dotPos)
                    drawCircle(color = colors.accent, radius = 3.dp.toPx(), center = dotPos)
                }
            }
        }
    }
}

@Composable
private fun WeekCourseBlock(
    course: Schedule.Course,
    narrow: Boolean,
    isLive: Boolean,
    isNext: Boolean,
    isDone: Boolean,
    isMust: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalKbColors.current
    val tint = colors.tintForCourse(course.name)
    val shape = RoundedCornerShape(8.dp)

    val bg = when {
        isLive -> colors.accent
        isNext -> colors.surface
        isDone -> if (colors.dark) Color.White.copy(alpha = 0.045f) else Color(0xFFF1F3F7)
        else -> tint.bg
    }
    val titleColor = when {
        isLive -> colors.onAccent
        isNext -> colors.text
        isDone -> colors.muted
        else -> tint.ink
    }
    val roomColor = when {
        isLive -> colors.onAccent.copy(alpha = 0.82f)
        isDone -> colors.muted.copy(alpha = 0.78f)
        else -> colors.muted
    }

    val displayName = if (narrow) shortCourseName(course.name) else course.name

    Box(
        modifier = modifier
            .then(
                if (isLive || isNext) {
                    Modifier.shadow(
                        elevation = if (isLive) 6.dp else 3.dp,
                        shape = shape,
                        ambientColor = colors.accent.copy(alpha = 0.35f),
                        spotColor = colors.accent.copy(alpha = 0.35f),
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(bg)
            .then(
                if (isNext) Modifier.border(1.4.dp, colors.accent, shape) else Modifier
            )
            .bouncyClick(pressedScale = 0.93f, onClick = onClick),
    ) {
        if (isMust) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .fillMaxSize()
                    .background(colors.must),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (isMust) 6.dp else 5.dp,
                    end = 4.dp,
                    top = 4.dp,
                    bottom = 4.dp,
                ),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = displayName,
                fontSize = 11.sp,
                lineHeight = 13.5.sp,
                fontWeight = if (isDone) FontWeight.Normal else FontWeight.SemiBold,
                color = titleColor,
                maxLines = if (course.endSection - course.startSection >= 2) 4 else 3,
                overflow = TextOverflow.Ellipsis,
            )
            val room = course.room.ifBlank { "未排地点" }
            Text(
                text = room,
                fontSize = 9.5.sp,
                lineHeight = 11.5.sp,
                color = roomColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun layoutDayLanes(courses: List<Schedule.Course>): List<PlacedTile> {
    val result = mutableListOf<PlacedTile>()
    val group = mutableListOf<Pair<Schedule.Course, Int>>()
    val laneEnds = mutableListOf<Int>()
    var groupMaxEnd = 0

    fun flush() {
        val count = laneEnds.size.coerceAtLeast(1)
        for ((c, lane) in group) result += PlacedTile(c, lane, count)
        group.clear()
        laneEnds.clear()
        groupMaxEnd = 0
    }

    for (course in courses.sortedBy { it.startSection }) {
        if (course.startSection > groupMaxEnd && group.isNotEmpty()) flush()
        val lane = laneEnds.indexOfFirst { it < course.startSection }.takeIf { it >= 0 } ?: laneEnds.size
        if (lane == laneEnds.size) laneEnds += course.endSection else laneEnds[lane] = course.endSection
        group += course to lane
        groupMaxEnd = maxOf(groupMaxEnd, course.endSection)
    }
    if (group.isNotEmpty()) flush()
    return result
}

private fun yAtTime(rows: List<GridPeriodRow>, time: LocalTime): Float? {
    if (rows.isEmpty() || time < rows.first().period.start || time > rows.last().period.end) return null
    for (i in rows.indices) {
        val r = rows[i]
        if (!time.isBefore(r.period.start) && !time.isAfter(r.period.end)) {
            val dur = ChronoUnit.SECONDS.between(r.period.start, r.period.end).coerceAtLeast(1L)
            val elapsed = ChronoUnit.SECONDS.between(r.period.start, time)
            return r.topDp + (r.bottomDp - r.topDp) * (elapsed.toFloat() / dur)
        }
        val next = rows.getOrNull(i + 1)
        if (next != null && time.isAfter(r.period.end) && time.isBefore(next.period.start)) {
            val gapDur = ChronoUnit.SECONDS.between(r.period.end, next.period.start).coerceAtLeast(1L)
            val elapsed = ChronoUnit.SECONDS.between(r.period.end, time)
            return r.bottomDp + (next.topDp - r.bottomDp) * (elapsed.toFloat() / gapDur)
        }
    }
    return null
}
