package top.nyqking.kb.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlin.math.cos
import kotlin.math.sin

enum class MenuGlyph {
    REFRESH, HOLIDAY, EXPORT, BELL, TILE, UPDATE, DEMO, LOGOUT, EXAM, TASK, SHARE, COMPARE,
    ADD_COURSE, GRADES, FREE_ROOM, APPEARANCE, BACKUP,
}

/** 菜单里的一项；trailing 是右侧的小状态（如“已开启”） */
data class MenuEntry(
    val glyph: MenuGlyph,
    val label: String,
    val trailing: String? = null,
    val trailingAccent: Boolean = false,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

private val MENU_SHAPE = RoundedCornerShape(24.dp)
private val SHADOW_PAD = 14.dp

/**
 * 右上角“更多”菜单：圆角玻璃卡片，从按钮处弹簧展开。
 * 顶部是账号和课表更新时间，下面按组排列，组之间用细线分隔，退出登录单独放在最下面。
 * 放在按钮所在的 Box 里使用，[anchorHeight] 是按钮高度。
 */
@Composable
fun HeaderMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    anchorHeight: Dp,
    title: String,
    subtitle: String,
    groups: List<List<MenuEntry>>,
) {
    val colors = LocalKbColors.current
    val density = LocalDensity.current
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = expanded
    if (!visible.currentState && !visible.targetState) return

    // 卡片四周留出阴影的空间；位置抵消掉这部分，让卡片右边缘和按钮对齐、顶部在按钮下方 8dp
    val offset = with(density) { IntOffset(SHADOW_PAD.roundToPx(), (anchorHeight + 8.dp - SHADOW_PAD).roundToPx()) }
    Popup(
        alignment = Alignment.TopEnd,
        offset = offset,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(tween(120)) + scaleIn(
                initialScale = 0.82f,
                transformOrigin = TransformOrigin(0.92f, 0f),
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
            ),
            exit = fadeOut(tween(110)) + scaleOut(
                targetScale = 0.9f,
                transformOrigin = TransformOrigin(0.92f, 0f),
                animationSpec = tween(130),
            ),
        ) {
            Box(Modifier.padding(SHADOW_PAD)) {
                Column(
                    modifier = Modifier
                        .width(252.dp)
                        .heightIn(max = 560.dp)
                        .shadow(
                            elevation = 18.dp,
                            shape = MENU_SHAPE,
                            ambientColor = Color.Black.copy(alpha = if (colors.dark) 0.5f else 0.16f),
                            spotColor = Color.Black.copy(alpha = if (colors.dark) 0.5f else 0.16f),
                        )
                        .clip(MENU_SHAPE)
                        .background(colors.surface)
                        .border(1.dp, colors.border.copy(alpha = 0.7f), MENU_SHAPE)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                ) {
                    // 账号与课表状态
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KbLogoMark(size = 30.dp)
                        Spacer(Modifier.width(11.dp))
                        Column {
                            Text(
                                title,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TabNumStyle,
                            )
                            Text(
                                subtitle,
                                fontSize = 11.5.sp,
                                color = colors.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TabNumStyle,
                            )
                        }
                    }
                    groups.forEach { group ->
                        Box(
                            Modifier
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.divider),
                        )
                        group.forEach { entry ->
                            MenuRow(entry) {
                                onDismiss()
                                entry.onClick()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(entry: MenuEntry, onClick: () -> Unit) {
    val colors = LocalKbColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tint = if (entry.destructive) colors.must else colors.accent
    val pressBg by animateColorAsState(
        targetValue = if (pressed) (if (entry.destructive) colors.mustSoft else colors.surfaceSubtle) else colors.surface,
        animationSpec = tween(if (pressed) 60 else 220),
        label = "menuPress",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .height(46.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(pressBg)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = if (colors.dark) 0.18f else 0.1f)),
            contentAlignment = Alignment.Center,
        ) {
            MenuIcon(entry.glyph, tint)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            entry.label,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = if (entry.destructive) colors.must else colors.text,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        if (entry.trailing != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (entry.trailingAccent) colors.accentSoft else colors.surfaceSubtle)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    entry.trailing,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (entry.trailingAccent) colors.accent else colors.muted,
                    style = TabNumStyle,
                )
            }
        }
    }
}

@Composable
private fun MenuIcon(glyph: MenuGlyph, color: Color) {
    if (glyph == MenuGlyph.BELL) {
        IconBell(color = color, size = 17.dp)
        return
    }
    Canvas(Modifier.size(17.dp)) {
        val s = size.minDimension / 24f
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, p(x1, y1), p(x2, y2), strokeWidth = stroke.width, cap = StrokeCap.Round)

        when (glyph) {
            MenuGlyph.REFRESH -> {
                drawArc(color, 20f, 280f, false, p(5f, 5f), Size(14f * s, 14f * s), style = stroke)
                arrowHead(color, stroke, center = p(12f, 12f), radius = 7f * s, angleDeg = 300f, s = s)
            }
            MenuGlyph.HOLIDAY -> {
                calendar(color, stroke, s)
                line(8.5f, 14f, 15.5f, 14f)
                line(13.5f, 12f, 15.5f, 14f)
                line(15.5f, 17.5f, 8.5f, 17.5f)
                line(10.5f, 19.5f, 8.5f, 17.5f)
            }
            MenuGlyph.EXPORT -> {
                val tray = Path().apply {
                    moveTo(5f * s, 13.5f * s)
                    lineTo(5f * s, 19f * s)
                    lineTo(19f * s, 19f * s)
                    lineTo(19f * s, 13.5f * s)
                }
                drawPath(tray, color, style = stroke)
                line(12f, 15f, 12f, 4.5f)
                line(8.5f, 8f, 12f, 4.5f)
                line(15.5f, 8f, 12f, 4.5f)
            }
            MenuGlyph.TILE -> {
                val r = CornerRadius(2.2f * s)
                drawRoundRect(color, p(4f, 4f), Size(6.8f * s, 6.8f * s), r)
                drawRoundRect(color, p(13.2f, 4f), Size(6.8f * s, 6.8f * s), r, style = stroke)
                drawRoundRect(color, p(4f, 13.2f), Size(6.8f * s, 6.8f * s), r, style = stroke)
                drawRoundRect(color, p(13.2f, 13.2f), Size(6.8f * s, 6.8f * s), r, style = stroke)
            }
            MenuGlyph.UPDATE -> {
                drawCircle(color, 8.5f * s, p(12f, 12f), style = stroke)
                line(12f, 7.5f, 12f, 16f)
                line(8.8f, 12.8f, 12f, 16f)
                line(15.2f, 12.8f, 12f, 16f)
            }
            MenuGlyph.DEMO -> {
                val star = Path().apply {
                    moveTo(12f * s, 3.5f * s)
                    quadraticTo(13f * s, 11f * s, 20.5f * s, 12f * s)
                    quadraticTo(13f * s, 13f * s, 12f * s, 20.5f * s)
                    quadraticTo(11f * s, 13f * s, 3.5f * s, 12f * s)
                    quadraticTo(11f * s, 11f * s, 12f * s, 3.5f * s)
                    close()
                }
                drawPath(star, color, style = stroke)
            }
            MenuGlyph.LOGOUT -> {
                val door = Path().apply {
                    moveTo(12.5f * s, 4.5f * s)
                    lineTo(6.5f * s, 4.5f * s)
                    quadraticTo(5f * s, 4.5f * s, 5f * s, 6f * s)
                    lineTo(5f * s, 18f * s)
                    quadraticTo(5f * s, 19.5f * s, 6.5f * s, 19.5f * s)
                    lineTo(12.5f * s, 19.5f * s)
                }
                drawPath(door, color, style = stroke)
                line(10f, 12f, 20f, 12f)
                line(16.5f, 8.5f, 20f, 12f)
                line(16.5f, 15.5f, 20f, 12f)
            }
            MenuGlyph.EXAM -> {
                drawRoundRect(color, p(5.5f, 3.5f), Size(13f * s, 17f * s), CornerRadius(2.5f * s), style = stroke)
                line(9f, 9f, 15f, 9f)
                line(9f, 12.5f, 15f, 12.5f)
                line(9f, 16f, 12.5f, 16f)
            }
            MenuGlyph.TASK -> {
                drawRoundRect(color, p(4.5f, 4.5f), Size(15f * s, 15f * s), CornerRadius(3.5f * s), style = stroke)
                line(8.5f, 12.2f, 11f, 14.7f)
                line(11f, 14.7f, 15.8f, 9.6f)
            }
            MenuGlyph.SHARE -> {
                drawCircle(color, 2.6f * s, p(17.5f, 6f), style = stroke)
                drawCircle(color, 2.6f * s, p(6.5f, 12f), style = stroke)
                drawCircle(color, 2.6f * s, p(17.5f, 18f), style = stroke)
                line(8.8f, 10.8f, 15.2f, 7.2f)
                line(8.8f, 13.2f, 15.2f, 16.8f)
            }
            MenuGlyph.COMPARE -> {
                drawCircle(color, 5.6f * s, p(9.2f, 12f), style = stroke)
                drawCircle(color, 5.6f * s, p(14.8f, 12f), style = stroke)
            }
            MenuGlyph.ADD_COURSE -> {
                drawCircle(color, 8.5f * s, p(12f, 12f), style = stroke)
                line(12f, 8f, 12f, 16f)
                line(8f, 12f, 16f, 12f)
            }
            MenuGlyph.GRADES -> {
                line(5f, 19f, 19f, 19f)
                line(7.5f, 19f, 7.5f, 13f)
                line(12f, 19f, 12f, 8.5f)
                line(16.5f, 19f, 16.5f, 5.5f)
            }
            MenuGlyph.FREE_ROOM -> {
                drawRoundRect(color, p(4.5f, 4.5f), Size(15f * s, 15f * s), CornerRadius(2.5f * s), style = stroke)
                line(9.5f, 4.5f, 9.5f, 19.5f)
                line(14.5f, 11.5f, 16f, 11.5f)
            }
            MenuGlyph.APPEARANCE -> {
                drawCircle(color, 8.2f * s, p(12f, 12f), style = stroke)
                drawCircle(color, 2.2f * s, p(9f, 10f))
                drawCircle(color, 2.2f * s, p(14.5f, 9.5f))
                drawCircle(color, 2.2f * s, p(15f, 14.5f))
            }
            MenuGlyph.BACKUP -> {
                drawRoundRect(color, p(4.5f, 5f), Size(15f * s, 14f * s), CornerRadius(3f * s), style = stroke)
                line(8f, 12f, 16f, 12f)
                line(13f, 9f, 16f, 12f)
                line(13f, 15f, 16f, 12f)
            }
            MenuGlyph.BELL -> Unit
        }
    }
}

private fun DrawScope.calendar(color: Color, stroke: Stroke, s: Float) {
    drawRoundRect(color, Offset(4f * s, 5.5f * s), Size(16f * s, 14.5f * s), CornerRadius(3f * s), style = stroke)
    drawLine(color, Offset(4f * s, 10f * s), Offset(20f * s, 10f * s), strokeWidth = stroke.width)
    drawLine(color, Offset(8.5f * s, 3.5f * s), Offset(8.5f * s, 7f * s), strokeWidth = stroke.width, cap = StrokeCap.Round)
    drawLine(color, Offset(15.5f * s, 3.5f * s), Offset(15.5f * s, 7f * s), strokeWidth = stroke.width, cap = StrokeCap.Round)
}

/** 在圆弧 angleDeg 处画一个顺时针方向的箭头 */
private fun DrawScope.arrowHead(color: Color, stroke: Stroke, center: Offset, radius: Float, angleDeg: Float, s: Float) {
    val a = Math.toRadians(angleDeg.toDouble())
    val tip = Offset(center.x + radius * cos(a).toFloat(), center.y + radius * sin(a).toFloat())
    // 顺时针切线方向
    val dir = a + Math.PI / 2
    val len = 4.6f * s
    for (spread in listOf(Math.toRadians(140.0), Math.toRadians(-140.0))) {
        val b = dir + spread
        drawLine(color, tip, Offset(tip.x + len * cos(b).toFloat(), tip.y + len * sin(b).toFloat()), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}
