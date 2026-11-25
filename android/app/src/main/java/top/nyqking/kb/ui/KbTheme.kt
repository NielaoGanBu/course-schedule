package top.nyqking.kb.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.nyqking.kb.Schedule
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

@Immutable
data class CourseTint(val bg: Color, val ink: Color)

@Immutable
data class KbColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val border: Color,
    val divider: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val must: Color,
    val mustSoft: Color,
    val mustInk: Color,
    val mustBorder: Color,
    val glowMain: Color,
    val glowHi: Color,
    val glowSoft: Color,
    val mustGlowHi: Color,
    val dockBg: Color,
    val dockBorder: Color,
    val dockActiveBg: Color,
    val dockActiveInk: Color,
    val rulerEmpty: Color,
    val rulerHas: Color,
    val rulerDone: Color,
    val tickMajor: Color,
    val tickMinor: Color,
    val courseTints: List<CourseTint>,
)

private val LightKbColors = KbColors(
    dark = false,
    bg = Color(0xFFF3F5F9),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFAFBFD),
    surfaceSubtle = Color(0xFFF0F3F8),
    border = Color(0xFFE2E6EE),
    divider = Color(0xFFECEFF4),
    text = Color(0xFF0E121B),
    muted = Color(0xFF646E80),
    accent = Color(0xFF2556D8),
    accentSoft = Color(0xFFEDF2FE),
    onAccent = Color(0xFFFFFFFF),
    must = Color(0xFFD92D3A),
    mustSoft = Color(0xFFFEF2F2),
    mustInk = Color(0xFF9F1239),
    mustBorder = Color(0xFFFECDD3),
    glowMain = Color(0xFF2556D8),
    glowHi = Color(0xFF8EB3FF),
    glowSoft = Color(0x472556D8),
    mustGlowHi = Color(0xFFFF989E),
    dockBg = Color(0xFFFFFFFF),
    dockBorder = Color(0xFFD9DFEB),
    dockActiveBg = Color(0xFF111622),
    dockActiveInk = Color(0xFFFFFFFF),
    rulerEmpty = Color(0xFFECEFF4),
    rulerHas = Color(0xFF7C8596),
    rulerDone = Color(0xFFCFD5DF),
    tickMajor = Color(0xFF9CA4B2),
    tickMinor = Color(0xFFD1D6DF),
    courseTints = listOf(
        CourseTint(Color(0xFFEDF2FE), Color(0xFF1E3A8A)),
        CourseTint(Color(0xFFECFEFF), Color(0xFF155E75)),
        CourseTint(Color(0xFFF3F0FF), Color(0xFF5B21B6)),
        CourseTint(Color(0xFFECFDF5), Color(0xFF065F46)),
        CourseTint(Color(0xFFFEFCE8), Color(0xFF854D0E)),
        CourseTint(Color(0xFFFAF5FF), Color(0xFF7E22CE)),
    ),
)

private val DarkKbColors = KbColors(
    dark = true,
    bg = Color(0xFF0B0F17),
    surface = Color(0xFF131926),
    surfaceElevated = Color(0xFF172032),
    surfaceSubtle = Color(0xFF1B2436),
    border = Color(0x17FFFFFF),
    divider = Color(0x14FFFFFF),
    text = Color(0xFFF1F5F9),
    muted = Color(0xFF8B97AD),
    accent = Color(0xFF5B8FFF),
    accentSoft = Color(0x295B8FFF),
    onAccent = Color(0xFFFFFFFF),
    must = Color(0xFFF43F5E),
    mustSoft = Color(0x29F43F5E),
    mustInk = Color(0xFFFDA4AF),
    mustBorder = Color(0x52F43F5E),
    glowMain = Color(0xFF4C82FB),
    glowHi = Color(0xFFA8CBFF),
    glowSoft = Color(0x594C82FB),
    mustGlowHi = Color(0xFFFDA4AF),
    dockBg = Color(0xFF161E2E),
    dockBorder = Color(0x2BFFFFFF),
    dockActiveBg = Color(0xFFF1F5F9),
    dockActiveInk = Color(0xFF0B0F17),
    rulerEmpty = Color(0x17FFFFFF),
    rulerHas = Color(0xFF64748B),
    rulerDone = Color(0x33FFFFFF),
    tickMajor = Color(0x47FFFFFF),
    tickMinor = Color(0x1FFFFFFF),
    courseTints = listOf(
        CourseTint(Color(0xFF1D283E), Color(0xFF93C5FD)),
        CourseTint(Color(0xFF1A2A2E), Color(0xFF67E8F9)),
        CourseTint(Color(0xFF24233C), Color(0xFFC4B5FD)),
        CourseTint(Color(0xFF1A2B24), Color(0xFF86EFAC)),
        CourseTint(Color(0xFF2B251D), Color(0xFFFCD34D)),
        CourseTint(Color(0xFF2B1F2E), Color(0xFFF0ABFC)),
    ),
)

val LocalKbColors = staticCompositionLocalOf { LightKbColors }

@Composable
fun KbTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val kb = if (darkTheme) DarkKbColors else LightKbColors
    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = kb.accent,
            onPrimary = kb.onAccent,
            primaryContainer = kb.accentSoft,
            background = kb.bg,
            onBackground = kb.text,
            surface = kb.surface,
            onSurface = kb.text,
            surfaceVariant = kb.surfaceSubtle,
            onSurfaceVariant = kb.muted,
            outline = kb.border,
            error = kb.must,
            errorContainer = kb.mustSoft,
        )
    } else {
        lightColorScheme(
            primary = kb.accent,
            onPrimary = kb.onAccent,
            primaryContainer = kb.accentSoft,
            background = kb.bg,
            onBackground = kb.text,
            surface = kb.surface,
            onSurface = kb.text,
            surfaceVariant = kb.surfaceSubtle,
            onSurfaceVariant = kb.muted,
            outline = kb.border,
            error = kb.must,
            errorContainer = kb.mustSoft,
        )
    }

    CompositionLocalProvider(LocalKbColors provides kb) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content,
        )
    }
}

// ---------- Formatting & Domain Helpers ----------

private val HM_FMT = DateTimeFormatter.ofPattern("HH:mm")

fun LocalTime.hm(): String = format(HM_FMT)
fun LocalDate.md(): String = "${monthValue}月${dayOfMonth}日"

fun Schedule.Course.sectionsText(): String =
    if (startSection == endSection) "第 $startSection 节" else "第 $startSection–$endSection 节"

/** 教务对未排教室的课会填“未排地点”，不当作有效地点显示在大字位 */
fun hasValidRoom(room: String): Boolean {
    val t = room.trim()
    return t.isNotEmpty() && !t.startsWith("未排")
}

private val NICKNAMES = listOf(
    Regex("^毛泽东思想和中国特色社会主义理论体系概论") to "毛概",
    Regex("^习近平新时代中国特色社会主义思想概论") to "习概",
    Regex("^马克思主义基本原理") to "马原",
    Regex("^思想道德与法治") to "思修",
    Regex("^中国近现代史纲要") to "近代史纲要",
)

fun shortCourseName(name: String): String =
    NICKNAMES.firstOrNull { (re, _) -> re.containsMatchIn(name) }?.second ?: name

/** 周课表窄格专用精简名：先套常用简称，再去掉“（双语）”等次要标签，保留完整名在详情页查看 */
fun compactWeekName(name: String): String {
    val nick = shortCourseName(name)
    if (nick != name) return nick
    return name
        .replace(Regex("[（(](双语|全英文|全英语|通识|选修|必修|实验|实践)[）)]"), "")
        .trim()
        .ifEmpty { name }
}

fun shortTeachers(teacher: String): String {
    val list = teacher.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }
    return when {
        list.isEmpty() -> ""
        list.size > 2 -> "${list.first()}等 ${list.size} 位老师"
        else -> list.joinToString("、")
    }
}

fun formatWeeksText(raw: String): String =
    raw.replace(Regex("(\\d)-(\\d)"), "$1–$2")
        .replace(Regex("(\\d)周"), "$1 周")
        .replace(",", "，")

fun formatDuration(mins: Long): String {
    val safe = mins.coerceAtLeast(1)
    if (safe < 60) return "$safe 分钟"
    val h = safe / 60
    val m = safe % 60
    return if (m == 0L) "$h 小时" else "$h 小时 $m 分钟"
}

fun relativeDayLabel(today: LocalDate, target: LocalDate): String =
    when (ChronoUnit.DAYS.between(today, target)) {
        0L -> "今天"
        1L -> "明天"
        2L -> "后天"
        else -> target.md()
    }

fun KbColors.tintForCourse(name: String): CourseTint =
    courseTints[abs(name.hashCode()) % courseTints.size]

val TabNumStyle = TextStyle(fontFeatureSettings = "tnum")

// ---------- Custom Minimal Swiss Vector Icons ----------

@Composable
fun KbLogoMark(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 24f
        drawRoundRect(
            color = Color(0xFF0A0A0A),
            topLeft = Offset(1f * s, 1f * s),
            size = Size(22f * s, 22f * s),
            cornerRadius = CornerRadius(5.5f * s, 5.5f * s),
        )
        val r = CornerRadius(1.1f * s, 1.1f * s)
        drawRoundRect(Color.White, Offset(5f * s, 5f * s), Size(4f * s, 6f * s), r)
        drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(10f * s, 5f * s), Size(4f * s, 4f * s), r)
        drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(15f * s, 5f * s), Size(4f * s, 9f * s), r)
        drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(5f * s, 13f * s), Size(4f * s, 6f * s), r)
        drawRoundRect(Color(0xFF3D7FE0), Offset(10f * s, 11f * s), Size(4f * s, 8f * s), r)
    }
}

@Composable
fun IconMoreDots(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val r = this.size.minDimension * 0.085f
        val cy = this.size.height / 2f
        val cx = this.size.width / 2f
        val gap = this.size.width * 0.28f
        drawCircle(color, r, Offset(cx - gap, cy))
        drawCircle(color, r, Offset(cx, cy))
        drawCircle(color, r, Offset(cx + gap, cy))
    }
}

@Composable
fun IconChevron(
    left: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            if (left) {
                moveTo(w * 0.62f, h * 0.22f)
                lineTo(w * 0.34f, h * 0.50f)
                lineTo(w * 0.62f, h * 0.78f)
            } else {
                moveTo(w * 0.38f, h * 0.22f)
                lineTo(w * 0.66f, h * 0.50f)
                lineTo(w * 0.38f, h * 0.78f)
            }
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun IconClose(color: Color, modifier: Modifier = Modifier, size: Dp = 15.dp) {
    Canvas(modifier = modifier.size(size)) {
        val pad = this.size.minDimension * 0.24f
        val end = this.size.minDimension - pad
        val stroke = 1.8.dp.toPx()
        drawLine(color, Offset(pad, pad), Offset(end, end), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(end, pad), Offset(pad, end), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
fun IconShieldCheck(color: Color, modifier: Modifier = Modifier, size: Dp = 15.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 16f
        val shield = Path().apply {
            moveTo(8f * s, 1.5f * s)
            lineTo(2.75f * s, 3.5f * s)
            lineTo(2.75f * s, 7.5f * s)
            cubicTo(2.75f * s, 10.7f * s, 4.95f * s, 13.1f * s, 8f * s, 14.5f * s)
            cubicTo(11.05f * s, 13.1f * s, 13.25f * s, 10.7f * s, 13.25f * s, 7.5f * s)
            lineTo(13.25f * s, 3.5f * s)
            close()
        }
        val check = Path().apply {
            moveTo(5.6f * s, 8.0f * s)
            lineTo(7.3f * s, 9.7f * s)
            lineTo(10.4f * s, 6.4f * s)
        }
        val stroke = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(shield, color, style = stroke)
        drawPath(check, color, style = stroke)
    }
}

@Composable
fun IconBell(
    color: Color,
    filled: Boolean = false,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val bell = Path().apply {
            moveTo(18f * s, 14.5f * s)
            lineTo(18f * s, 10f * s)
            cubicTo(18f * s, 6.6f * s, 15.4f * s, 4f * s, 12f * s, 4f * s)
            cubicTo(8.6f * s, 4f * s, 6f * s, 6.6f * s, 6f * s, 10f * s)
            lineTo(6f * s, 14.5f * s)
            lineTo(4.2f * s, 17.2f * s)
            cubicTo(3.9f * s, 17.7f * s, 4.2f * s, 18.4f * s, 4.9f * s, 18.4f * s)
            lineTo(19.1f * s, 18.4f * s)
            cubicTo(19.8f * s, 18.4f * s, 20.1f * s, 17.7f * s, 19.8f * s, 17.2f * s)
            close()
        }
        val stroke = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (filled) {
            drawPath(bell, color.copy(alpha = 0.16f))
        }
        drawPath(bell, color, style = stroke)
        // 顶部小环
        drawLine(color, Offset(12f * s, 2.3f * s), Offset(12f * s, 4f * s), strokeWidth = 1.75.dp.toPx(), cap = StrokeCap.Round)
        // 底部铃舌
        val clapper = Path().apply {
            moveTo(9.8f * s, 18.6f * s)
            cubicTo(10.1f * s, 20.4f * s, 11f * s, 21.3f * s, 12f * s, 21.3f * s)
            cubicTo(13f * s, 21.3f * s, 13.9f * s, 20.4f * s, 14.2f * s, 18.6f * s)
        }
        drawPath(clapper, color, style = stroke)
    }
}
