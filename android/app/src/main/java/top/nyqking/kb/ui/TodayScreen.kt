package top.nyqking.kb.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import top.nyqking.kb.BuildConfig
import top.nyqking.kb.NextClassTile
import top.nyqking.kb.Schedule
import top.nyqking.kb.ScheduleStore
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Composable
fun TodayScreen(
    saved: ScheduleStore.Saved,
    now: LocalDateTime,
    remindersEnabled: Boolean,
    onOpenReminders: () -> Unit,
    onOpenCourse: (Schedule.Course, Int) -> Unit,
    onRefresh: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenCalendarExport: () -> Unit,
    onOpenHolidays: () -> Unit,
    onShowToast: (String) -> Unit,
    onLogout: () -> Unit,
    agenda: List<top.nyqking.kb.AgendaItem> = emptyList(),
    onOpenExams: () -> Unit = {},
    onOpenAgenda: (top.nyqking.kb.AgendaItem?) -> Unit = {},
    onToggleDone: (top.nyqking.kb.AgendaItem) -> Unit = {},
    onOpenShare: () -> Unit = {},
    onOpenCompare: () -> Unit = {},
    onOpenAddCourse: () -> Unit = {},
    onOpenGrades: () -> Unit = {},
    onOpenFreeRooms: () -> Unit = {},
    onOpenAppearance: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onLoadDemo: (() -> Unit)? = null,
) {
    val colors = LocalKbColors.current
    val schedule = saved.schedule
    val notice = remember(schedule, saved.savedAt, now.toLocalDate()) { termNotice(schedule, saved.savedAt, now.toLocalDate()) }
    val date = now.toLocalDate()
    val currentWeek = schedule.weekOf(date)
    val todaySlots = schedule.slotsOn(date)
    val live = schedule.liveAt(now)
    val next = if (live == null) schedule.nextAfter(now) else null
    val focus = live ?: next
    val focusMustReason = focus?.let { schedule.mustReason(it) }
    val focusMust = focusMustReason != null
    val focusOffset = focus?.let { ChronoUnit.DAYS.between(date, it.date) } ?: 0L
    val isQuietFocus = focus != null && live == null && focusOffset > 0L

    val scrollState = rememberScrollState()
    var heroBottomPx by remember { mutableStateOf(Float.MAX_VALUE) }
    val floatCutoffPx = with(LocalDensity.current) { 108.dp.toPx() }
    val showMiniFloat by remember(focus) {
        derivedStateOf { focus != null && scrollState.value > 0 && heroBottomPx < floatCutoffPx }
    }

    val ambientColor by animateColorAsState(
        targetValue = if (focusMust) colors.must else colors.accent,
        animationSpec = tween(500),
        label = "ambientWash",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // 顶部柔和环境光晕（随“不得翘课”平滑过渡）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ambientColor.copy(alpha = if (colors.dark) 0.16f else 0.085f),
                            ambientColor.copy(alpha = if (colors.dark) 0.04f else 0.02f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        // 预先算好页面上所有独立矩形区块的总数，驱动多卡片级联惯性依次分开/弹回
        val nextClassDay = remember(schedule, date) { findNextClassDay(schedule, date) }
        val todayCardCount = todaySlots.size.coerceAtLeast(1)
        val laterCardCount = nextClassDay?.second?.size ?: 0
        // 0: Header, 1: HeroCard, 2: TodayTitle, 3..: TodayCards, (LaterTitle + LaterCards), Footer
        val totalElasticBlocks = 3 + todayCardCount + 1 + (if (laterCardCount > 0) 1 + laterCardCount else 0) + 1

        // 上下滚动越界物理橡皮筋 + 多卡片级联惯性弹性容器
        ElasticOverscrollBox(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .statusBarsPadding()
                    .padding(horizontal = 18.dp),
            ) {
                var blockIdx = 0

                Spacer(Modifier.height(14.dp))

                // 顶部日期标题 + 提醒铃铛 + 更多菜单
                ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                    TodayHeader(
                        date = date,
                        username = saved.username,
                        savedAt = saved.savedAt,
                        schedule = schedule,
                        currentWeek = currentWeek,
                        todaySlots = todaySlots,
                        remindersEnabled = remindersEnabled,
                        focusMust = focusMust,
                        onOpenReminders = onOpenReminders,
                        onRefresh = onRefresh,
                        onCheckUpdate = onCheckUpdate,
                        onOpenCalendarExport = onOpenCalendarExport,
                        onOpenHolidays = onOpenHolidays,
                        onOpenExams = onOpenExams,
                        onOpenAgenda = { onOpenAgenda(null) },
                        onOpenShare = onOpenShare,
                        onOpenCompare = onOpenCompare,
                        onOpenAddCourse = onOpenAddCourse,
                        onOpenGrades = onOpenGrades,
                        onOpenFreeRooms = onOpenFreeRooms,
                        onOpenAppearance = onOpenAppearance,
                        onOpenBackup = onOpenBackup,
                        onShowToast = onShowToast,
                        onLogout = onLogout,
                        onLoadDemo = onLoadDemo,
                    )
                }

                // 开学前 / 退改选 / 学期结束：提示更新课表
                if (notice != null) {
                    Spacer(Modifier.height(12.dp))
                    TermNoticeCard(text = notice, onClick = onRefresh)
                }

                Spacer(Modifier.height(18.dp))

                // 方案 A 招牌：悬浮 + 边缘流光「正在上课 / 下一节课」核心卡片
                ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                    StaggeredReveal(index = 0, stepDelayMs = 36, offsetDp = 12.dp) {
                        Box(
                            modifier = Modifier.onGloballyPositioned { coords ->
                                heroBottomPx = coords.positionInWindow().y + coords.size.height
                            },
                        ) {
                            HeroNextClassCard(
                                schedule = schedule,
                                now = now,
                                todaySlots = todaySlots,
                                focus = focus,
                                live = live != null,
                                offsetDays = focusOffset,
                                isQuiet = isQuietFocus,
                                mustReason = focusMustReason,
                                onClick = focus?.let { slot -> { onOpenCourse(slot.originalCourse, slot.week) } },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))

                // 今天的课：每门课都是独立悬浮圆角矩形，下拉/上拉/滑动时依次拉开间距、依次弹性回弹
                ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                    SectionTitleRow(
                        title = if (todaySlots.isNotEmpty()) "今天 · ${todaySlots.size} 门课" else "今天",
                        trailing = if (todaySlots.isNotEmpty()) "点击查看详情" else null,
                    )
                }
                Spacer(Modifier.height(9.dp))
                if (todaySlots.isEmpty()) {
                    ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                        val off = schedule.dayInfo(date)?.takeIf { it.off }
                        EmptyDayCard(
                            if (off != null) "${off.name.ifBlank { "放假" }}，今天的课停上，好好休息。"
                            else "今天没有安排课程，好好休息。",
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        todaySlots.forEachIndexed { idx, slot ->
                            ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                                StaggeredReveal(index = idx + 1, stepDelayMs = 36, offsetDp = 10.dp) {
                                    SingleCourseCard(
                                        schedule = schedule,
                                        slot = slot,
                                        now = now,
                                        isToday = true,
                                        onOpenCourse = onOpenCourse,
                                    )
                                }
                            }
                        }
                    }
                }

                // 考试 + 自己的日程与作业
                Spacer(Modifier.height(22.dp))
                ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                    TodayPlannerBlock(
                        schedule = schedule,
                        agenda = agenda,
                        now = now,
                        onOpenExams = onOpenExams,
                        onOpenAgenda = onOpenAgenda,
                        onToggleDone = onToggleDone,
                    )
                }

                // 下一个上课日（明天 / 后天 / 下周一等）：同样每门课独立弹性分离
                if (nextClassDay != null) {
                    val (laterDate, laterSlots) = nextClassDay
                    val rel = relativeDayLabel(date, laterDate)
                    val dayName = Schedule.DAY_NAMES[laterDate.dayOfWeek.value]
                    Spacer(Modifier.height(22.dp))
                    ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                        SectionTitleRow(title = "$rel · $dayName · ${laterSlots.size} 门课")
                    }
                    Spacer(Modifier.height(9.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        laterSlots.forEach { slot ->
                            ElasticCard(index = blockIdx++, totalCount = totalElasticBlocks) {
                                SingleCourseCard(
                                    schedule = schedule,
                                    slot = slot,
                                    now = now,
                                    isToday = false,
                                    onOpenCourse = onOpenCourse,
                                )
                            }
                        }
                    }
                }

                // 更新时间注脚
                saved.savedAt?.atZone(ZoneId.systemDefault())?.let { zdt ->
                    Spacer(Modifier.height(20.dp))
                    ElasticCard(
                        index = blockIdx,
                        totalCount = totalElasticBlocks,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "课表更新于 ${zdt.toLocalDate().md()} ${zdt.toLocalTime().hm()} · 已离线缓存",
                                fontSize = 11.5.sp,
                                color = colors.muted.copy(alpha = 0.78f),
                                style = TabNumStyle,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(96.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
        }

        // 状态栏顶部渐变遮罩，避免滚动内容与时间/信号图标重叠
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

        // 向下滚动大卡片离开视野后，顶栏下方弹性滑出的「悬浮流光迷你卡」
        AnimatedVisibility(
            visible = showMiniFloat && focus != null,
            enter = fadeIn(tween(180)) +
                slideInVertically(spring(dampingRatio = 0.68f, stiffness = 360f)) { -it } +
                scaleIn(initialScale = 0.93f, animationSpec = spring(dampingRatio = 0.68f, stiffness = 360f)),
            exit = fadeOut(tween(160)) +
                slideOutVertically(tween(200)) { -it / 2 } +
                scaleOut(targetScale = 0.94f, animationSpec = tween(160)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 16.dp, end = 16.dp),
        ) {
            if (focus != null) {
                MiniFloatNextCard(
                    focus = focus,
                    now = now,
                    live = live != null,
                    offsetDays = focusOffset,
                    isQuiet = isQuietFocus,
                    mustReason = focusMustReason,
                    onClick = { onOpenCourse(focus.course, focus.week) },
                )
            }
        }
    }
}

@Composable
private fun TodayHeader(
    date: LocalDate,
    username: String,
    savedAt: java.time.Instant?,
    schedule: Schedule,
    currentWeek: Int?,
    todaySlots: List<Schedule.Slot>,
    remindersEnabled: Boolean,
    focusMust: Boolean,
    onOpenReminders: () -> Unit,
    onRefresh: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenCalendarExport: () -> Unit,
    onOpenHolidays: () -> Unit,
    onOpenExams: () -> Unit,
    onOpenAgenda: () -> Unit,
    onOpenShare: () -> Unit,
    onOpenCompare: () -> Unit,
    onOpenAddCourse: () -> Unit,
    onOpenGrades: () -> Unit,
    onOpenFreeRooms: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenBackup: () -> Unit,
    onShowToast: (String) -> Unit,
    onLogout: () -> Unit,
    onLoadDemo: (() -> Unit)?,
) {
    val colors = LocalKbColors.current
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }

    val subtitle = when {
        currentWeek == null -> "暂未读到开学日期，可先查看周课表"
        currentWeek < 1 -> {
            val start = schedule.dateOf(1, 1)
            val days = start?.let { ChronoUnit.DAYS.between(date, it).coerceAtLeast(1) }
            if (days != null) "还有 $days 天开学" else "学期尚未开始"
        }
        currentWeek > schedule.maxWeek -> "第 $currentWeek 周 · 这学期的课已经结束"
        schedule.dayInfo(date)?.off == true -> "第 $currentWeek 周 · ${schedule.dayInfo(date)?.name?.ifBlank { null } ?: "放假"}，今天停课"
        schedule.dayInfo(date)?.asDate != null -> {
            val src = schedule.dayInfo(date)!!.asDate!!
            "第 $currentWeek 周 · 调休，上 ${src.md()}（${Schedule.DAY_NAMES[src.dayOfWeek.value]}）的课"
        }
        todaySlots.isEmpty() -> "第 $currentWeek 周 · 今天没有课"
        else -> "第 $currentWeek 周 · 今天 ${todaySlots.size} 门课，${todaySlots.last().end.hm()} 下课"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${date.md()} ${Schedule.DAY_NAMES[date.dayOfWeek.value]}",
                fontSize = 26.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                color = colors.text,
                style = TabNumStyle,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = colors.muted,
                style = TabNumStyle,
            )
        }

        Spacer(Modifier.width(10.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 上课提醒铃铛按钮（带开启态指示点 + 弹簧回弹）
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (remindersEnabled) colors.accentSoft else colors.surface)
                    .border(
                        1.dp,
                        if (remindersEnabled) colors.accent.copy(alpha = 0.28f) else colors.border,
                        CircleShape,
                    )
                    .bouncyClick(pressedScale = 0.88f, role = Role.Button, onClick = onOpenReminders),
                contentAlignment = Alignment.Center,
            ) {
                IconBell(
                    color = if (remindersEnabled) colors.accent else colors.muted,
                    filled = remindersEnabled,
                    size = 18.dp,
                )
                if (remindersEnabled) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 7.dp, end = 7.dp)
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(if (focusMust) colors.must else colors.accent),
                    )
                }
            }

            // 更多选项按钮
            Box {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(1.dp, colors.border, CircleShape)
                        .bouncyClick(pressedScale = 0.88f, role = Role.Button) { menuExpanded = true },
                    contentAlignment = Alignment.Center,
                ) {
                    IconMoreDots(color = colors.muted)
                }

                HeaderMenu(
                    expanded = menuExpanded,
                    onDismiss = { menuExpanded = false },
                    anchorHeight = 38.dp,
                    title = if (username.isNotBlank()) "学号 $username" else "演示课表",
                    subtitle = savedAt?.atZone(ZoneId.systemDefault())?.let { "课表更新于 ${it.toLocalDate().md()} ${it.toLocalTime().hm()}" }
                        ?: "上理课表",
                    groups = listOfNotNull(
                        listOf(
                            MenuEntry(MenuGlyph.REFRESH, "更新课表", onClick = onRefresh),
                            MenuEntry(MenuGlyph.ADD_COURSE, "手动加课", onClick = onOpenAddCourse),
                            MenuEntry(MenuGlyph.EXAM, "考试安排", onClick = onOpenExams),
                            MenuEntry(MenuGlyph.GRADES, "成绩与 GPA", onClick = onOpenGrades),
                            MenuEntry(MenuGlyph.FREE_ROOM, "空教室速查", onClick = onOpenFreeRooms),
                            MenuEntry(MenuGlyph.TASK, "日程与作业", onClick = onOpenAgenda),
                            MenuEntry(MenuGlyph.HOLIDAY, "放假与调休", onClick = onOpenHolidays),
                        ),
                        listOf(
                            MenuEntry(MenuGlyph.SHARE, "分享与锁屏壁纸", onClick = onOpenShare),
                            MenuEntry(MenuGlyph.COMPARE, "和同学对比空闲", onClick = onOpenCompare),
                            MenuEntry(MenuGlyph.EXPORT, "导出到日历", onClick = onOpenCalendarExport),
                        ),
                        listOfNotNull(
                            MenuEntry(
                                MenuGlyph.BELL,
                                "上课通知提醒",
                                trailing = if (remindersEnabled) "已开启" else "未开启",
                                trailingAccent = remindersEnabled,
                                onClick = onOpenReminders,
                            ),
                            MenuEntry(MenuGlyph.APPEARANCE, "外观与主题", onClick = onOpenAppearance),
                            MenuEntry(MenuGlyph.BACKUP, "备份与换机迁移", onClick = onOpenBackup),
                            if (NextClassTile.canAskToAdd()) {
                                MenuEntry(MenuGlyph.TILE, "添加下拉快捷开关") {
                                    NextClassTile.askToAdd(context, ContextCompat.getMainExecutor(context)) { added ->
                                        when (added) {
                                            true -> onShowToast("已添加，下拉通知栏就能看到下一节课")
                                            false -> Unit
                                            null -> onShowToast("请下拉通知栏 → 编辑快捷开关，把「下一节课」拖进去")
                                        }
                                    }
                                }
                            } else {
                                null
                            },
                        ),
                        listOfNotNull(
                            MenuEntry(MenuGlyph.UPDATE, "检查 App 更新", trailing = "v${BuildConfig.VERSION_NAME}", onClick = onCheckUpdate),
                            if (BuildConfig.DEBUG && onLoadDemo != null) MenuEntry(MenuGlyph.DEMO, "加载演示课表", onClick = onLoadDemo) else null,
                        ),
                        listOf(MenuEntry(MenuGlyph.LOGOUT, "退出登录", destructive = true, onClick = onLogout)),
                    ),
                )
            }
        }
    }
}

@Composable
private fun HeroNextClassCard(
    schedule: Schedule,
    now: LocalDateTime,
    todaySlots: List<Schedule.Slot>,
    focus: Schedule.Slot?,
    live: Boolean,
    offsetDays: Long,
    isQuiet: Boolean,
    mustReason: String?,
    onClick: (() -> Unit)?,
) {
    val colors = LocalKbColors.current
    val date = now.toLocalDate()
    val isMust = mustReason != null

    val pulseTransition = rememberInfiniteTransition(label = "liveDot")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(980, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dotAlpha",
    )

    FloatingGlowCard(
        modifier = Modifier.fillMaxWidth(),
        glowActive = focus != null,
        isMust = isMust,
        isLive = live,
        isQuiet = isQuiet,
        cornerRadius = 22.dp,
        elevation = 20.dp,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 14.dp),
        ) {
            if (focus == null) {
                val emptyTitle = when {
                    schedule.weekOf(date) == null -> "上课日期待同步"
                    schedule.isAfterTerm(date) -> "这学期的课上完了"
                    else -> "后面没有排课"
                }
                Text(
                    text = "接下来",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.muted,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = emptyTitle,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.text,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "调课或新学期时，可点击右上角「更新课表」。",
                    fontSize = 12.5.sp,
                    color = colors.muted,
                )
            } else {
                val course = focus.course
                val validRoom = hasValidRoom(course.room)
                val minutesLeft = Duration.between(now, if (live) focus.endAt else focus.startAt)
                    .toMinutes().coerceAtLeast(0L)
                val showBigCountdown = (live || offsetDays == 0L) && minutesLeft in 0L..59L
                val displayCountdown = minutesLeft.coerceAtLeast(1L)

                val stateLabel = when {
                    live && showBigCountdown -> "正在上课"
                    live -> "正在上课 · 还有 ${formatDuration(minutesLeft)}下课"
                    offsetDays == 0L && showBigCountdown -> "下一节课"
                    offsetDays == 0L -> "下一节 · ${formatDuration(minutesLeft)}后上课"
                    else -> {
                        val prefix = if (todaySlots.isNotEmpty()) "今天已上完" else "今天没课"
                        val whenStr = relativeDayLabel(date, focus.date)
                        val dayStr = Schedule.DAY_NAMES[focus.date.dayOfWeek.value]
                        "$prefix · 下一节在$whenStr（$dayStr）"
                    }
                }

                val stateInk = when {
                    isMust -> colors.must
                    isQuiet -> colors.muted
                    else -> colors.accent
                }
                val pillBg = when {
                    isMust -> colors.mustSoft
                    isQuiet -> colors.surfaceSubtle
                    else -> colors.accentSoft
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(pillBg)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.5.dp)
                                    .alpha(if (live || isMust) dotAlpha else 1f)
                                    .clip(CircleShape)
                                    .background(stateInk),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stateLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = stateInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (validRoom) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = course.name,
                                fontSize = 15.5.sp,
                                lineHeight = 21.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text.copy(alpha = 0.92f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = course.room,
                                fontSize = 32.sp,
                                lineHeight = 36.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.8).sp,
                                color = colors.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = course.name,
                                fontSize = 26.sp,
                                lineHeight = 32.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                                color = colors.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        val metaParts = buildList {
                            if (!validRoom) add(course.room.ifBlank { "未排地点" })
                            if (offsetDays > 0L) add(focus.date.md())
                            add("${focus.start.hm()}–${focus.end.hm()}")
                            add(course.sectionsText())
                            val t = shortTeachers(course.teacher)
                            if (t.isNotEmpty()) add(t)
                        }
                        Text(
                            text = metaParts.joinToString(" · "),
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            color = colors.muted,
                            style = TabNumStyle,
                        )
                    }

                    if (showBigCountdown) {
                        Spacer(Modifier.width(12.dp))
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .padding(vertical = 2.dp)
                                .background(colors.divider),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            Text(
                                text = if (minutesLeft == 0L) "<1" else displayCountdown.toString(),
                                fontSize = 34.sp,
                                lineHeight = 36.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = (-1.2).sp,
                                color = if (isMust) colors.must else colors.text,
                                style = TabNumStyle,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (live) "分钟后下课" else "分钟后上课",
                                fontSize = 11.5.sp,
                                color = colors.muted,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // 不得翘课红底圆角提示条（带微呼吸红点）
                if (isMust) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(colors.mustSoft)
                            .border(1.dp, colors.mustBorder, RoundedCornerShape(11.dp))
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .alpha(dotAlpha)
                                .clip(CircleShape)
                                .background(colors.must),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "不得翘课",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.must,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = mustReason.ifBlank { "已标记为重要课程" },
                            fontSize = 12.5.sp,
                            color = colors.mustInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Spacer(Modifier.height(15.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(12.dp))
            val rulerDate = focus?.date ?: date
            PrecisionDayRuler(
                periods = schedule.periodList(),
                slots = if (rulerDate == date) todaySlots else schedule.slotsOn(rulerDate),
                focus = focus,
                focusMust = isMust,
                nowTime = now.toLocalTime().takeIf { rulerDate == date },
            )
        }
    }
}

@Composable
private fun MiniFloatNextCard(
    focus: Schedule.Slot,
    now: LocalDateTime,
    live: Boolean,
    offsetDays: Long,
    isQuiet: Boolean,
    mustReason: String?,
    onClick: () -> Unit,
) {
    val colors = LocalKbColors.current
    val isMust = mustReason != null
    val course = focus.course
    val validRoom = hasValidRoom(course.room)
    val mins = Duration.between(now, if (live) focus.endAt else focus.startAt).toMinutes().coerceAtLeast(1L)
    val stateText = when {
        live -> "正在上课 · ${formatDuration(mins)}后下课"
        offsetDays == 0L -> "下一节 · ${formatDuration(mins)}后上课"
        else -> "${relativeDayLabel(now.toLocalDate(), focus.date)} ${focus.start.hm()} 上课"
    }
    val stateColor = when {
        isMust -> colors.must
        isQuiet -> colors.muted
        else -> colors.accent
    }

    FloatingGlowCard(
        modifier = Modifier.fillMaxWidth(),
        glowActive = true,
        isMust = isMust,
        isLive = live,
        isQuiet = isQuiet,
        cornerRadius = 18.dp,
        elevation = 14.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(stateColor),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isMust) "$stateText · 不得翘课" else stateText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = stateColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TabNumStyle,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = course.name,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (validRoom) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = course.room,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    color = colors.text,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SectionTitleRow(title: String, trailing: String? = null) {
    val colors = LocalKbColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold,
            color = colors.text,
            style = TabNumStyle,
        )
        if (trailing != null) {
            Text(
                text = trailing,
                fontSize = 11.5.sp,
                color = colors.muted,
            )
        }
    }
}

@Composable
private fun EmptyDayCard(message: String) {
    val colors = LocalKbColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        Text(text = message, fontSize = 13.5.sp, color = colors.muted)
    }
}

@Composable
private fun SingleCourseCard(
    schedule: Schedule,
    slot: Schedule.Slot,
    now: LocalDateTime,
    isToday: Boolean,
    onOpenCourse: (Schedule.Course, Int) -> Unit,
) {
    val colors = LocalKbColors.current
    val course = slot.course
    val isLive = isToday && !now.isBefore(slot.startAt) && now.isBefore(slot.endAt)
    val isDone = isToday && !now.isBefore(slot.endAt)
    val mustReason = schedule.mustReason(slot)
    val isMust = mustReason != null
    val shape = RoundedCornerShape(17.dp)

    val bg = when {
        isLive -> colors.accentSoft.copy(alpha = if (colors.dark) 0.55f else 0.75f)
        else -> colors.surface
    }
    val borderColor = when {
        isLive -> colors.accent.copy(alpha = 0.35f)
        isMust && !isDone -> colors.mustBorder
        else -> colors.border
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .bouncyClick(pressedScale = 0.968f) { onOpenCourse(course, slot.week) }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isLive) {
                Box(
                    modifier = Modifier
                        .size(13.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.22f)),
                )
            }
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .then(
                        when {
                            isLive -> Modifier.background(colors.accent)
                            isDone -> Modifier.border(1.4.dp, colors.muted.copy(alpha = 0.55f), CircleShape)
                            isMust -> Modifier.background(colors.must)
                            else -> Modifier.background(colors.muted.copy(alpha = 0.55f))
                        }
                    ),
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = course.name,
                fontSize = 14.5.sp,
                lineHeight = 20.sp,
                fontWeight = if (isDone) FontWeight.Medium else FontWeight.SemiBold,
                color = when {
                    isLive -> colors.accent
                    isDone -> colors.muted
                    else -> colors.text
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (isMust) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (mustReason.isBlank()) "不得翘课" else "不得翘课 · $mustReason",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.must,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                val sub = buildList {
                    add(course.sectionsText())
                    val t = shortTeachers(course.teacher)
                    if (t.isNotEmpty()) add(t)
                }.joinToString(" · ")
                Spacer(Modifier.height(2.dp))
                Text(
                    text = sub,
                    fontSize = 11.5.sp,
                    color = colors.muted.copy(alpha = if (isDone) 0.72f else 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TabNumStyle,
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${slot.start.hm()}–${slot.end.hm()}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (isLive) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isLive) colors.accent else colors.muted,
                style = TabNumStyle,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = course.room.ifBlank { "未排地点" },
                fontSize = 12.5.sp,
                fontWeight = if (isDone) FontWeight.Normal else FontWeight.SemiBold,
                color = if (isDone) colors.muted else colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun findNextClassDay(schedule: Schedule, today: LocalDate): Pair<LocalDate, List<Schedule.Slot>>? {
    for (i in 1..14) {
        val d = today.plusDays(i.toLong())
        val w = schedule.weekOf(d) ?: return null
        if (w > schedule.maxWeek) return null
        val slots = schedule.slotsOn(d)
        if (slots.isNotEmpty()) return d to slots
    }
    return null
}
