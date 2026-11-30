package top.nyqking.kb.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.nyqking.kb.AppearanceSettings
import top.nyqking.kb.Backup
import top.nyqking.kb.CoursePalette
import top.nyqking.kb.Schedule
import top.nyqking.kb.ThemeMode

// ---------------- #1 手动加课 / 编辑自定义课 ----------------

@Composable
fun CustomCourseSheet(
    existing: Schedule.Course?,
    maxWeek: Int,
    onSave: (Schedule.Course) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val colors = LocalKbColors.current
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var room by remember(existing) { mutableStateOf(existing?.room.orEmpty()) }
    var teacher by remember(existing) { mutableStateOf(existing?.teacher.orEmpty()) }
    var day by remember(existing) { mutableIntStateOf(existing?.day ?: 1) }
    var startSec by remember(existing) { mutableIntStateOf(existing?.startSection ?: 1) }
    var endSec by remember(existing) { mutableIntStateOf(existing?.endSection ?: 2) }
    var startWeek by remember(existing) { mutableIntStateOf(existing?.weeks?.minOrNull() ?: 1) }
    var endWeek by remember(existing) { mutableIntStateOf(existing?.weeks?.maxOrNull() ?: maxWeek.coerceAtLeast(16)) }
    // 0 = 每周, 1 = 单周, 2 = 双周
    var parity by remember(existing) {
        val ws = existing?.weeks.orEmpty()
        mutableIntStateOf(
            when {
                ws.size >= 2 && ws.all { it % 2 == 1 } -> 1
                ws.size >= 2 && ws.all { it % 2 == 0 } -> 2
                else -> 0
            },
        )
    }
    var error by remember { mutableStateOf<String?>(null) }

    KbSheet(onDismiss) {
        Text(
            if (existing == null) "手动添加课程" else "编辑自定义课程",
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = colors.text,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            "保存在本机，更新教务课表时自动保留，桌面小组件与课前提醒均同步生效。",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = colors.muted,
        )
        Spacer(Modifier.height(14.dp))

        KbField(name, { name = it.take(40); error = null }, "课程名称（如：考研数学强化、实验室组会）")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { KbField(room, { room = it.take(24) }, "教室 / 地点") }
            Box(Modifier.weight(1f)) { KbField(teacher, { teacher = it.take(20) }, "教师（选填）") }
        }

        Spacer(Modifier.height(14.dp))
        Text("星期", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.muted)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (d in 1..7) {
                val active = day == d
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) colors.accent else colors.surfaceSubtle)
                        .border(1.dp, if (active) colors.accent else colors.border, RoundedCornerShape(10.dp))
                        .bouncyClick(pressedScale = 0.92f) { day = d }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        Schedule.DAY_NAMES[d],
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) colors.onAccent else colors.text,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StepperTile(
                label = "开始节次",
                value = "第 $startSec 节",
                canDec = startSec > 1,
                canInc = startSec < 13,
                onDec = { startSec-- },
                onInc = { startSec++; if (endSec < startSec) endSec = startSec },
                modifier = Modifier.weight(1f),
            )
            StepperTile(
                label = "结束节次",
                value = "第 $endSec 节",
                canDec = endSec > startSec,
                canInc = endSec < 13,
                onDec = { endSec-- },
                onInc = { endSec++ },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StepperTile(
                label = "起始周",
                value = "第 $startWeek 周",
                canDec = startWeek > 1,
                canInc = startWeek < 24,
                onDec = { startWeek-- },
                onInc = { startWeek++; if (endWeek < startWeek) endWeek = startWeek },
                modifier = Modifier.weight(1f),
            )
            StepperTile(
                label = "结束周",
                value = "第 $endWeek 周",
                canDec = endWeek > startWeek,
                canInc = endWeek < 24,
                onDec = { endWeek-- },
                onInc = { endWeek++ },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))
        JellySegmentedControl(
            options = listOf("每周", "仅单周", "仅双周"),
            selectedIndex = parity,
            onSelect = { parity = it },
            accentActive = true,
        )

        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error!!, fontSize = 12.5.sp, color = colors.must)
        }

        Spacer(Modifier.height(16.dp))
        SheetButton(if (existing == null) "添加到课表" else "保存修改", primary = true) {
            val cleanName = name.trim()
            if (cleanName.isEmpty()) {
                error = "请填写课程名称"
                return@SheetButton
            }
            val weeks = (startWeek..endWeek).filter { w ->
                when (parity) {
                    1 -> w % 2 == 1
                    2 -> w % 2 == 0
                    else -> true
                }
            }.toSet()
            if (weeks.isEmpty()) {
                error = "所选周次范围内没有符合单双周的周次"
                return@SheetButton
            }
            val suffix = when (parity) {
                1 -> "(单)"
                2 -> "(双)"
                else -> ""
            }
            val weeksLabel = if (startWeek == endWeek) "${startWeek}周" else "${startWeek}-${endWeek}周$suffix"
            onSave(
                Schedule.Course(
                    name = cleanName,
                    room = room.trim(),
                    teacher = teacher.trim(),
                    day = day,
                    startSection = startSec,
                    endSection = endSec,
                    weeks = weeks,
                    weeksText = weeksLabel,
                    customId = existing?.customId.orEmpty(),
                ),
            )
        }

        if (existing != null && existing.isCustom && onDelete != null) {
            Spacer(Modifier.height(8.dp))
            SheetButton("删除这门自定义课", primary = false) { onDelete(existing.customId) }
        }
    }
}

// ---------------- #1 单节临时调课 / 改教室 / 标停课 ----------------

@Composable
fun SessionOverrideSheet(
    course: Schedule.Course,
    week: Int,
    current: Schedule.SessionOverride?,
    onSave: (Schedule.SessionOverride?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalKbColors.current
    var cancelled by remember(current) { mutableStateOf(current?.cancelled ?: false) }
    var room by remember(current) { mutableStateOf(current?.room?.ifBlank { course.room } ?: course.room) }
    var day by remember(current) { mutableIntStateOf(current?.day ?: course.day) }
    var startSec by remember(current) { mutableIntStateOf(current?.startSection ?: course.startSection) }
    var endSec by remember(current) { mutableIntStateOf(current?.endSection ?: course.endSection) }
    var note by remember(current) { mutableStateOf(current?.note.orEmpty()) }

    KbSheet(onDismiss) {
        Text("第 $week 周 · 临时调课", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
        Spacer(Modifier.height(3.dp))
        Text(
            "仅调整「${course.name}」第 $week 周这一节，不影响其他周，更新课表后依然保留。",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = colors.muted,
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (cancelled) colors.mustSoft else colors.surfaceSubtle)
                .border(1.dp, if (cancelled) colors.mustBorder else colors.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("本节临时停课", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = if (cancelled) colors.must else colors.text)
                Text("开启后当天不再提醒，周课表显示划掉标记", fontSize = 11.5.sp, color = colors.muted)
            }
            Switch(
                checked = cancelled,
                onCheckedChange = { cancelled = it },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.must,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = colors.border,
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }

        if (!cancelled) {
            Spacer(Modifier.height(12.dp))
            KbField(room, { room = it.take(24) }, "临时教室（默认原教室 ${course.room.ifBlank { "未排" }}）")

            Spacer(Modifier.height(12.dp))
            Text("调整到星期", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.muted)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (d in 1..7) {
                    val active = day == d
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) colors.accent else colors.surfaceSubtle)
                            .border(1.dp, if (active) colors.accent else colors.border, RoundedCornerShape(10.dp))
                            .bouncyClick(pressedScale = 0.92f) { day = d }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            Schedule.DAY_NAMES[d],
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) colors.onAccent else colors.text,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StepperTile(
                    label = "开始节次",
                    value = "第 $startSec 节",
                    canDec = startSec > 1,
                    canInc = startSec < 13,
                    onDec = { startSec-- },
                    onInc = { startSec++; if (endSec < startSec) endSec = startSec },
                    modifier = Modifier.weight(1f),
                )
                StepperTile(
                    label = "结束节次",
                    value = "第 $endSec 节",
                    canDec = endSec > startSec,
                    canInc = endSec < 13,
                    onDec = { endSec-- },
                    onInc = { endSec++ },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        KbField(note, { note = it.take(40) }, "备注（选填，如：老师群里通知改地点）")

        Spacer(Modifier.height(16.dp))
        SheetButton("保存临时调整", primary = true) {
            val cleanRoom = room.trim()
            val ov = Schedule.SessionOverride(
                cancelled = cancelled,
                room = if (!cancelled && cleanRoom != course.room) cleanRoom else "",
                day = if (!cancelled && day != course.day) day else null,
                startSection = if (!cancelled && startSec != course.startSection) startSec else null,
                endSection = if (!cancelled && endSec != course.endSection) endSec else null,
                note = note.trim(),
            )
            onSave(if (ov.isEmpty) null else ov)
        }
        if (current != null) {
            Spacer(Modifier.height(8.dp))
            SheetButton("恢复教务原安排", primary = false) { onSave(null) }
        }
    }
}

// ---------------- #8 外观与主题自定义 ----------------

@Composable
fun AppearanceSheet(
    settings: AppearanceSettings,
    onChange: (AppearanceSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalKbColors.current
    KbSheet(onDismiss) {
        Text("外观与主题", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
        Spacer(Modifier.height(3.dp))
        Text("实时生效，无需重启 App；纯黑 OLED 模式在夜间更省电护眼。", fontSize = 12.sp, color = colors.muted)
        Spacer(Modifier.height(16.dp))

        Text("深浅模式", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.muted)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemeMode.entries.forEach { mode ->
                val active = settings.themeMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) colors.accentSoft else colors.surfaceSubtle)
                        .border(1.2.dp, if (active) colors.accent else colors.border, RoundedCornerShape(12.dp))
                        .bouncyClick(pressedScale = 0.94f) { onChange(settings.copy(themeMode = mode)) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        mode.label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) colors.accent else colors.text,
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text("周课表色块风格", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.muted)
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CoursePalette.entries.forEach { pal ->
                val active = settings.palette == pal
                val previewSwatches = when (pal) {
                    CoursePalette.CLASSIC -> listOf(Color(0xFFEDF2FE), Color(0xFFECFEFF), Color(0xFFF3F0FF), Color(0xFFECFDF5))
                    CoursePalette.SWISS -> listOf(Color(0xFFF0F3F8), Color(0xFFEDF2F7), Color(0xFFEEF2FA), Color(0xFFF1F5F3))
                    CoursePalette.VIVID -> listOf(Color(0xFFDBEAFE), Color(0xFFCFFAFE), Color(0xFFEDE9FE), Color(0xFFD1FAE5))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (active) colors.accentSoft else colors.surfaceSubtle)
                        .border(1.2.dp, if (active) colors.accent else colors.border, RoundedCornerShape(14.dp))
                        .bouncyClick(pressedScale = 0.97f) { onChange(settings.copy(palette = pal)) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            pal.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) colors.accent else colors.text,
                        )
                        Text(pal.desc, fontSize = 11.5.sp, color = colors.muted)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        previewSwatches.forEach { sw ->
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(sw)
                                    .border(1.dp, colors.border, CircleShape),
                            )
                        }
                    }
                }
            }
        }

        if (settings.courseColors.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            SheetButton("清除 ${settings.courseColors.size} 门课的自定义颜色", primary = false) {
                onChange(settings.copy(courseColors = emptyMap()))
            }
        }
    }
}

// ---------------- #5 换机 / 重装一键备份迁移 ----------------

@Composable
fun BackupSheet(
    onRestored: () -> Unit,
    onShowToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val colors = LocalKbColors.current
    val scope = rememberCoroutineScope()

    val currentSummary = remember { runCatching { Backup.inspect(Backup.exportJson(app)) }.getOrNull() }
    var pendingRestore by remember { mutableStateOf<Pair<String, Backup.Summary>?>(null) }

    val saveFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = Backup.exportJson(app)
                    app.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        ?: error("无法写入文件")
                    true
                }.getOrDefault(false)
            }
            onShowToast(if (ok) "备份已保存到本地文件" else "保存备份失败，请重试")
        }
    }

    val openFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val text = app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("无法读取文件")
                    text to Backup.inspect(text)
                }
            }
            parsed.onSuccess { pendingRestore = it }
                .onFailure { onShowToast(it.message ?: "无法识别这个备份文件") }
        }
    }

    KbSheet(onDismiss) {
        Text("备份与换机迁移", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
        Spacer(Modifier.height(3.dp))
        Text(
            "纯本地加密无关的 JSON 文件，不含密码。换新手机或重装 App 时可一键带走全部课表、不得翘课标记、自定义课、备忘、作业与外观偏好。",
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = colors.muted,
        )
        Spacer(Modifier.height(14.dp))

        if (currentSummary != null) {
            BackupSummaryCard("当前设备数据", currentSummary)
            Spacer(Modifier.height(14.dp))
        }

        val pending = pendingRestore
        if (pending != null) {
            BackupSummaryCard("待恢复备份预览", pending.second, accent = true)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SheetButton("取消", primary = false) { pendingRestore = null }
                }
                Box(Modifier.weight(1f)) {
                    SheetButton("确认恢复", primary = true) {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) { runCatching { Backup.restore(app, pending.first) } }
                            res.onSuccess {
                                onRestored()
                                onShowToast("已成功恢复全部本机数据")
                                onDismiss()
                            }.onFailure { onShowToast("恢复失败：${it.message}") }
                        }
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        SheetButton("保存到文件", primary = true) {
                            saveFileLauncher.launch("usst-kb-backup.json")
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        SheetButton("发送给新手机", primary = false) {
                            scope.launch {
                                val json = withContext(Dispatchers.IO) { Backup.exportJson(app) }
                                runCatching { context.startActivity(Backup.shareIntent(app, json)) }
                                    .onFailure { onShowToast("分享失败：${it.message}") }
                            }
                        }
                    }
                }
                SheetButton("从备份文件恢复", primary = false) {
                    openFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
            }
        }
    }
}

@Composable
private fun BackupSummaryCard(title: String, s: Backup.Summary, accent: Boolean = false) {
    val colors = LocalKbColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (accent) colors.accentSoft else colors.surfaceSubtle)
            .border(1.dp, if (accent) colors.accent.copy(alpha = 0.35f) else colors.border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = if (accent) colors.accent else colors.text)
        val parts = listOfNotNull(
            "${s.courseCount} 门教务课".takeIf { s.courseCount > 0 },
            "${s.customCount} 门自定义课".takeIf { s.customCount > 0 },
            "${s.overrideCount} 条临时调课".takeIf { s.overrideCount > 0 },
            "${s.mustCount} 条不得翘课".takeIf { s.mustCount > 0 },
            "${s.noteCount} 条课程备忘".takeIf { s.noteCount > 0 },
            "${s.agendaCount} 条日程作业".takeIf { s.agendaCount > 0 },
            "${s.friendCount} 位同学课表".takeIf { s.friendCount > 0 },
            "${s.gradeCount} 条成绩记录".takeIf { s.gradeCount > 0 },
        )
        Text(
            if (parts.isEmpty()) "暂无可备份的数据" else parts.joinToString(" · "),
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            color = colors.muted,
            style = TabNumStyle,
        )
    }
}

@Composable
private fun StepperTile(
    label: String,
    value: String,
    canDec: Boolean,
    canInc: Boolean,
    onDec: () -> Unit,
    onInc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKbColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceSubtle)
            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 11.sp, color = colors.muted)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MiniStepBtn("−", enabled = canDec, onClick = onDec)
            Text(value, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = colors.text, style = TabNumStyle)
            MiniStepBtn("+", enabled = canInc, onClick = onInc)
        }
    }
}

@Composable
private fun MiniStepBtn(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = LocalKbColors.current
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(if (enabled) colors.surface else Color.Transparent)
            .border(1.dp, if (enabled) colors.border else colors.border.copy(alpha = 0.4f), CircleShape)
            .bouncyClick(enabled = enabled, pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (enabled) colors.text else colors.muted.copy(alpha = 0.4f))
    }
}
