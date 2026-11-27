package top.nyqking.kb.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.nyqking.kb.ClassReminders
import top.nyqking.kb.Schedule
import java.time.LocalDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailSheet(
    schedule: Schedule,
    course: Schedule.Course,
    week: Int,
    now: LocalDateTime,
    reminderSettings: ClassReminders.Settings,
    onOpenReminders: () -> Unit,
    onSaveMark: (Schedule.Mark?) -> Unit,
    onAddTask: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalKbColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentMark = schedule.markFor(course, week)
    var editingMust by remember(course, week) { mutableStateOf(false) }

    val start = schedule.period(course.startSection).start.hm()
    val end = schedule.period(course.endSection).end.hm()
    val classDate = schedule.dateOf(week, course.day)
    val today = now.toLocalDate()
    val liveSlot = schedule.liveAt(now)
    val nextSlot = schedule.nextAfter(now)
    val statusPrefix = when {
        liveSlot?.course == course && liveSlot.week == week -> "正在上课 · "
        nextSlot?.course == course && nextSlot.week == week && nextSlot.date == today -> "下一节 · "
        else -> ""
    }
    val whenLine = buildString {
        append(statusPrefix)
        if (classDate != null) append("${classDate.md()} ")
        append("${Schedule.DAY_NAMES[course.day]} ${course.sectionsText()} · $start–$end")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.text,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = colors.border,
                width = 38.dp,
                height = 4.dp,
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            // 0. 标题 + 关闭按钮（交错入场第 1 拍）
            StaggeredReveal(index = 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = course.name,
                            fontSize = 21.sp,
                            lineHeight = 27.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.text,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = whenLine,
                            fontSize = 13.sp,
                            fontWeight = if (statusPrefix.isNotEmpty()) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (statusPrefix.isNotEmpty()) colors.accent else colors.muted,
                            style = TabNumStyle,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceSubtle)
                            .bouncyClick(pressedScale = 0.86f, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconClose(color = colors.muted, size = 14.dp)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // 1. 原地弹性展开的「不得翘课」管理卡（交错入场第 2 拍）
            StaggeredReveal(index = 1) {
                MustAttendSection(
                    mark = currentMark,
                    editing = editingMust,
                    singleLabel = "只这一节 · ${classDate?.md() ?: "第 $week 周"}",
                    reminderSettings = reminderSettings,
                    onOpenReminders = onOpenReminders,
                    onStartEdit = { editingMust = true },
                    onCancelEdit = { editingMust = false },
                    onClear = {
                        onSaveMark(null)
                        editingMust = false
                    },
                    onSave = { mark ->
                        onSaveMark(mark)
                        editingMust = false
                    },
                )
            }

            Spacer(Modifier.height(10.dp))
            HintChip(text = "＋ 给这门课添加作业 / DDL", color = colors.accent, onClick = onAddTask)

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(14.dp))

            // 2. 课程事实信息表（交错入场第 3 拍）
            StaggeredReveal(index = 2) {
                val location = listOf(course.room.ifBlank { "未排地点" }, course.campus)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                val facts = listOf(
                    "地点" to location,
                    "教师" to course.teacher.replace(',', '、').replace('，', '、').ifBlank { "—" },
                    "学分" to course.credit.ifBlank { "—" },
                    "考核" to course.assessment.ifBlank { "—" },
                    "教学班" to course.classGroup.ifBlank { "—" },
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((k, v) in facts) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = k,
                                fontSize = 13.5.sp,
                                color = colors.muted,
                                modifier = Modifier.width(68.dp),
                            )
                            Text(
                                text = v,
                                fontSize = 13.5.sp,
                                fontWeight = if (k == "地点") FontWeight.SemiBold else FontWeight.Normal,
                                color = colors.text,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(14.dp))

            // 3. 上课周次条（交错入场第 4 拍）
            StaggeredReveal(index = 3) {
                Column {
                    val currentWeek = schedule.weekOf(today)
                    val totalWeeks = maxOf(schedule.maxWeek, course.weeks.maxOrNull() ?: 1)
                    val weeksSummary = buildString {
                        val formatted = formatWeeksText(course.weeksText)
                        if (formatted.isNotBlank()) append("$formatted · ")
                        append("共 ${course.weeks.size} 周")
                        if (currentWeek != null && currentWeek in 1..totalWeeks) {
                            append("，现在是第 $currentWeek 周")
                        }
                    }
                    Text(
                        text = weeksSummary,
                        fontSize = 12.5.sp,
                        color = colors.muted,
                        style = TabNumStyle,
                    )
                    Spacer(Modifier.height(10.dp))

                    val columns = 8
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (rowWeeks in (1..totalWeeks).chunked(columns)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                for (n in rowWeeks) {
                                    val hasClass = n in course.weeks
                                    val isCurrent = n == currentWeek
                                    val chipShape = RoundedCornerShape(7.dp)
                                    val chipBg = when {
                                        isCurrent && hasClass -> colors.accent
                                        hasClass -> colors.surfaceSubtle
                                        else -> Color.Transparent
                                    }
                                    val chipInk = when {
                                        isCurrent && hasClass -> colors.onAccent
                                        isCurrent -> colors.accent
                                        hasClass -> colors.text
                                        else -> colors.muted.copy(alpha = 0.55f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(28.dp)
                                            .clip(chipShape)
                                            .background(chipBg)
                                            .then(
                                                if (isCurrent && !hasClass) {
                                                    Modifier.border(1.2.dp, colors.accent, chipShape)
                                                } else {
                                                    Modifier
                                                }
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = n.toString(),
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = if (isCurrent || hasClass) FontWeight.SemiBold else FontWeight.Normal,
                                            color = chipInk,
                                            textAlign = TextAlign.Center,
                                            style = TabNumStyle,
                                        )
                                    }
                                }
                                repeat(columns - rowWeeks.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MustAttendSection(
    mark: Schedule.Mark?,
    editing: Boolean,
    singleLabel: String,
    reminderSettings: ClassReminders.Settings,
    onOpenReminders: () -> Unit,
    onStartEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onClear: () -> Unit,
    onSave: (Schedule.Mark) -> Unit,
) {
    val colors = LocalKbColors.current
    val modeKey = when {
        editing -> 2
        mark != null -> 1
        else -> 0
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.72f, stiffness = 360f)),
    ) {
        AnimatedContent(
            targetState = modeKey,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(initialScale = 0.97f, animationSpec = tween(180))) togetherWith fadeOut(tween(130))
            },
            label = "mustSection",
        ) { mode ->
            when (mode) {
                0 -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.surfaceSubtle)
                            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                            .bouncyClick(pressedScale = 0.97f, onClick = onStartEdit)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "设为「不得翘课」",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "开启后流光转警示红，并触发课前强提醒",
                                fontSize = 11.5.sp,
                                color = colors.muted,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.surface)
                                .border(1.dp, colors.border, RoundedCornerShape(999.dp))
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "标记",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accent,
                            )
                        }
                    }
                }

                1 -> {
                    val m = mark ?: return@AnimatedContent
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.mustSoft)
                            .border(1.dp, colors.mustBorder, RoundedCornerShape(16.dp))
                            .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "不得翘课",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.must,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (m.single) singleLabel else "这门课每一节",
                                fontSize = 12.5.sp,
                                color = colors.mustInk.copy(alpha = 0.82f),
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = m.reason.ifBlank { "未填写理由" },
                            fontSize = 13.5.sp,
                            color = if (m.reason.isBlank()) colors.muted else colors.mustInk,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // 联动提示：是否已启用强提醒
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.surface.copy(alpha = 0.72f))
                                    .bouncyClick(pressedScale = 0.94f, onClick = onOpenReminders)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconBell(
                                    color = if (reminderSettings.enabled) colors.must else colors.muted,
                                    filled = reminderSettings.enabled,
                                    size = 13.dp,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (reminderSettings.enabled && reminderSettings.mustStrongEnabled) {
                                        "课前强提醒已开"
                                    } else {
                                        "开启课前强提醒"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (reminderSettings.enabled) colors.mustInk else colors.muted,
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .bouncyClick(pressedScale = 0.92f, onClick = onClear)
                                        .padding(horizontal = 8.dp, vertical = 5.dp),
                                ) {
                                    Text("取消标记", color = colors.muted, fontSize = 13.sp)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(colors.must.copy(alpha = 0.12f))
                                        .bouncyClick(pressedScale = 0.92f, onClick = onStartEdit)
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text("修改", color = colors.must, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                else -> {
                    var single by remember(mark) { mutableStateOf(mark?.single ?: true) }
                    var reason by remember(mark) { mutableStateOf(mark?.reason.orEmpty()) }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.surfaceSubtle)
                            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                    ) {
                        Text(
                            text = "不得翘课设置",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.must,
                        )
                        Spacer(Modifier.height(10.dp))

                        // 果冻滑动二选一分段控件
                        JellySegmentedControl(
                            options = listOf(singleLabel, "这门课每一节"),
                            selectedIndex = if (single) 0 else 1,
                            onSelect = { single = it == 0 },
                            dangerActive = true,
                        )

                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = reason,
                            onValueChange = { if (it.length <= 60) reason = it },
                            placeholder = {
                                Text(
                                    text = "理由（选填），如：要点名、期中前划重点",
                                    fontSize = 13.sp,
                                    color = colors.muted.copy(alpha = 0.75f),
                                )
                            },
                            maxLines = 2,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accent,
                                unfocusedBorderColor = colors.border,
                                focusedContainerColor = colors.surface,
                                unfocusedContainerColor = colors.surface,
                                focusedTextColor = colors.text,
                                unfocusedTextColor = colors.text,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .bouncyClick(pressedScale = 0.92f, onClick = onCancelEdit)
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("取消", color = colors.muted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.dockActiveBg)
                                    .bouncyClick(pressedScale = 0.92f) {
                                        onSave(Schedule.Mark(single, reason.trim().replace(Regex("\\s+"), " ")))
                                    }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "保存",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.dockActiveInk,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
