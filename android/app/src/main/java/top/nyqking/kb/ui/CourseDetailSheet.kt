package top.nyqking.kb.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import top.nyqking.kb.Schedule
import java.time.LocalDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseDetailSheet(
    schedule: Schedule,
    course: Schedule.Course,
    week: Int,
    now: LocalDateTime,
    onSaveMark: (Schedule.Mark?) -> Unit,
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
            // 标题 + 关闭按钮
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
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    IconClose(color = colors.muted, size = 14.dp)
                }
            }

            Spacer(Modifier.height(16.dp))

            // 原地展开的「不得翘课」管理卡（告别丑陋的原生 AlertDialog）
            MustAttendSection(
                mark = currentMark,
                editing = editingMust,
                singleLabel = "只这一节 · ${classDate?.md() ?: "第 $week 周"}",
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

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(14.dp))

            // 课程事实信息表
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

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = colors.divider)
            Spacer(Modifier.height(14.dp))

            // 上课周次条（正确区分 4 种状态：本周上课 / 本周不上 / 非本周上课 / 非本周不上）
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

@Composable
private fun MustAttendSection(
    mark: Schedule.Mark?,
    editing: Boolean,
    singleLabel: String,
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

    AnimatedContent(
        targetState = modeKey,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "mustSection",
    ) { mode ->
        when (mode) {
            0 -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surfaceSubtle)
                        .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                        .clickable(onClick = onStartEdit)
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
                            text = "开启后首页悬浮卡边缘流光转为警示红",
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
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.mustSoft)
                        .border(1.dp, colors.mustBorder, RoundedCornerShape(14.dp))
                        .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = onClear) {
                            Text("取消标记", color = colors.muted, fontSize = 13.sp)
                        }
                        TextButton(onClick = onStartEdit) {
                            Text("修改", color = colors.must, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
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

                    // 范围二选一分段按钮
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ScopeOptionChip(
                            text = singleLabel,
                            selected = single,
                            modifier = Modifier.weight(1f),
                            onClick = { single = true },
                        )
                        ScopeOptionChip(
                            text = "这门课每一节",
                            selected = !single,
                            modifier = Modifier.weight(1f),
                            onClick = { single = false },
                        )
                    }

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

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onCancelEdit) {
                            Text("取消", color = colors.muted, fontSize = 13.5.sp)
                        }
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = { onSave(Schedule.Mark(single, reason.trim().replace(Regex("\\s+"), " "))) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.dockActiveBg,
                                contentColor = colors.dockActiveInk,
                            ),
                        ) {
                            Text("保存", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeOptionChip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalKbColors.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(shape)
            .background(if (selected) colors.mustSoft else colors.surface)
            .border(1.dp, if (selected) colors.must else colors.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.mustInk else colors.text,
            maxLines = 1,
        )
    }
}
