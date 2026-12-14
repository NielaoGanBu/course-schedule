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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.nyqking.kb.AppearanceSettings
import top.nyqking.kb.CoursePalette
import top.nyqking.kb.Schedule
import top.nyqking.kb.ThemeMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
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

private val OledKbColors = DarkKbColors.copy(
    bg = Color(0xFF000000),
    surface = Color(0xFF0C0F16),
    surfaceElevated = Color(0xFF121826),
    surfaceSubtle = Color(0xFF151C2B),
    dockBg = Color(0xFF0E131E),
)

private val SwissLightTints = listOf(
    CourseTint(Color(0xFFF0F3F8), Color(0xFF1E293B)),
    CourseTint(Color(0xFFEDF2F7), Color(0xFF334155)),
    CourseTint(Color(0xFFEEF2FA), Color(0xFF1E3A8A)),
    CourseTint(Color(0xFFF1F5F3), Color(0xFF14532D)),
    CourseTint(Color(0xFFF5F3F0), Color(0xFF713F12)),
    CourseTint(Color(0xFFF3F1F8), Color(0xFF4C1D95)),
)
private val SwissDarkTints = listOf(
    CourseTint(Color(0xFF171D29), Color(0xFFCBD5E1)),
    CourseTint(Color(0xFF1A2232), Color(0xFF93C5FD)),
    CourseTint(Color(0xFF192228), Color(0xFF99F6E4)),
    CourseTint(Color(0xFF1D1D2B), Color(0xFFC4B5FD)),
    CourseTint(Color(0xFF21201B), Color(0xFFFDE68A)),
    CourseTint(Color(0xFF211C24), Color(0xFFF5D0FE)),
)
private val VividLightTints = listOf(
    CourseTint(Color(0xFFDBEAFE), Color(0xFF1D4ED8)),
    CourseTint(Color(0xFFCFFAFE), Color(0xFF0E7490)),
    CourseTint(Color(0xFFEDE9FE), Color(0xFF6D28D9)),
    CourseTint(Color(0xFFD1FAE5), Color(0xFF047857)),
    CourseTint(Color(0xFFFEF3C7), Color(0xFFB45309)),
    CourseTint(Color(0xFFFCE7F3), Color(0xFFBE185D)),
)
private val VividDarkTints = listOf(
    CourseTint(Color(0xFF172C52), Color(0xFF93C5FD)),
    CourseTint(Color(0xFF13333D), Color(0xFF67E8F9)),
    CourseTint(Color(0xFF2B1F54), Color(0xFFD8B4FE)),
    CourseTint(Color(0xFF123629), Color(0xFF6EE7B7)),
    CourseTint(Color(0xFF3F2B11), Color(0xFFFCD34D)),
    CourseTint(Color(0xFF421A32), Color(0xFFF9A8D4)),
)

val LocalKbColors = staticCompositionLocalOf { LightKbColors }
val LocalCourseColorOverrides = staticCompositionLocalOf<Map<String, Int>> { emptyMap() }

@Composable
fun KbTheme(
    appearance: AppearanceSettings = AppearanceSettings(),
    darkTheme: Boolean = when (appearance.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.OLED -> true
    },
    content: @Composable () -> Unit,
) {
    val base = when {
        appearance.themeMode == ThemeMode.OLED -> OledKbColors
        darkTheme -> DarkKbColors
        else -> LightKbColors
    }
    val tints = when (appearance.palette) {
        CoursePalette.CLASSIC -> base.courseTints
        CoursePalette.SWISS -> if (darkTheme) SwissDarkTints else SwissLightTints
        CoursePalette.VIVID -> if (darkTheme) VividDarkTints else VividLightTints
    }
    val kb = base.copy(courseTints = tints)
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

    CompositionLocalProvider(
        LocalKbColors provides kb,
        LocalCourseColorOverrides provides appearance.courseColors,
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content,
        )
    }
}

// ---------- Formatting & Domain Helpers ----------

private val HM_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val HM_OFFSET_FMT = DateTimeFormatter.ofPattern("HH:mm 'UTC'xxx")

fun LocalTime.hm(): String = format(HM_FMT)

/** 分享链接分开存起止文案，和页面、提醒使用相同的跨日与时差标注。 */
internal fun clockRangeParts(start: Instant, end: Instant?, zone: ZoneId): Pair<String, String> {
    val localStart = start.atZone(zone)
    val localEnd = end?.atZone(zone) ?: return localStart.format(HM_FMT) to ""
    val format = if (localStart.offset == localEnd.offset) HM_FMT else HM_OFFSET_FMT
    val endDay = if (localEnd.toLocalDate() != localStart.toLocalDate()) "${localEnd.toLocalDate().md()} " else ""
    return localStart.format(format) to (endDay + localEnd.format(format))
}

internal fun clockRange(start: Instant, end: Instant, zone: ZoneId): String {
    val (from, to) = clockRangeParts(start, end, zone)
    return "$from–$to"
}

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

fun KbColors.tintForCourse(name: String, customOverrides: Map<String, Int> = emptyMap()): CourseTint {
    val custom = customOverrides[name]
    val idx = if (custom != null && custom in courseTints.indices) custom else abs(name.hashCode()) % courseTints.size
    return courseTints[idx]
}

val TabNumStyle = TextStyle(fontFeatureSettings = "tnum")

// ---------- Custom Minimal Swiss Vector Icons (A3 红蓝双焦点) ----------

@Composable
fun KbLogoMark(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 108f
        val bgCorner = CornerRadius(24f * s, 24f * s)
        // 深曜石底色 + 蓝红微光
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF192033), Color(0xFF0E121D), Color(0xFF080B12)),
                start = Offset.Zero,
                end = Offset(108f * s, 108f * s),
            ),
            topLeft = Offset.Zero,
            size = Size(108f * s, 108f * s),
            cornerRadius = bgCorner,
        )
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x663B78FF), Color.Transparent),
                center = Offset(58f * s, 70f * s),
                radius = 58f * s,
            ),
            topLeft = Offset.Zero,
            size = Size(108f * s, 108f * s),
            cornerRadius = bgCorner,
        )
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x4DE03642), Color.Transparent),
                center = Offset(86f * s, 34f * s),
                radius = 44f * s,
            ),
            topLeft = Offset.Zero,
            size = Size(108f * s, 108f * s),
            cornerRadius = bgCorner,
        )

        val r = CornerRadius(6f * s, 6f * s)
        // 左列
        drawRoundRect(Color(0xF0EAF0FA), Offset(20f * s, 21f * s), Size(19f * s, 30f * s), r)
        drawRoundRect(Color(0x38FFFFFF), Offset(20f * s, 57f * s), Size(19f * s, 30f * s), r)
        // 中列：上磨砂 + 下发光钴蓝
        drawRoundRect(Color(0x38FFFFFF), Offset(44.5f * s, 21f * s), Size(19f * s, 20f * s), r)
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF609BFF), Color(0xFF224EC8)),
                start = Offset(44.5f * s, 47f * s),
                end = Offset(63.5f * s, 87f * s),
            ),
            topLeft = Offset(44.5f * s, 47f * s),
            size = Size(19f * s, 40f * s),
            cornerRadius = r,
        )
        // 右列：上绯红不得翘课 + 红竖条，下磨砂
        drawRoundRect(Color(0x47FF5E66), Offset(69f * s, 21f * s), Size(19f * s, 42f * s), r)
        drawRoundRect(Color(0xFFFF4D57), Offset(72f * s, 26f * s), Size(3f * s, 32f * s), CornerRadius(1.5f * s, 1.5f * s))
        drawRoundRect(Color(0x30FFFFFF), Offset(69f * s, 69f * s), Size(19f * s, 18f * s), r)
        // 精密现在线与蓝白圆点
        drawRoundRect(Color(0xE689B6FF), Offset(16f * s, 63f * s), Size(76f * s, 2.4f * s), CornerRadius(1.2f * s, 1.2f * s))
        drawCircle(Color.White, radius = 4.8f * s, center = Offset(54f * s, 64.2f * s))
        drawCircle(Color(0xFF2453D0), radius = 2.3f * s, center = Offset(54f * s, 64.2f * s))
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

/** 「我的」入口：头像轮廓 */
@Composable
fun IconPerson(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, radius = 4f * s, center = Offset(12f * s, 8f * s), style = stroke)
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(4.5f * s, 13f * s),
            size = Size(15f * s, 15f * s),
            style = stroke,
        )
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
