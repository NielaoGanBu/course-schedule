package top.nyqking.kb.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 全站统一弹簧按压回弹修饰符：
 * 按下时干脆压低，松手时欠阻尼弹簧 Q 弹回弹，并附带轻触觉反馈。
 */
fun Modifier.bouncyClick(
    enabled: Boolean = true,
    pressedScale: Float = 0.945f,
    haptic: Boolean = true,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.9f, stiffness = 950f)
        } else {
            spring(dampingRatio = 0.46f, stiffness = 420f)
        },
        label = "bouncyScale",
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = {
                if (haptic) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        )
}

/**
 * iOS 风格上下越界橡皮筋弹性滚动容器：
 * 禁用原生生硬拉伸效果，用阻尼弹簧实现顶部下拉 / 底部上拉的丝滑物理回弹。
 */
@Composable
fun ElasticOverscrollBox(
    modifier: Modifier = Modifier,
    maxPullDp: Dp = 110.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val maxPullPx = with(LocalDensity.current) { maxPullDp.toPx() }
    val overscrollY = remember { Animatable(0f) }

    val connection = remember(maxPullPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val cur = overscrollY.value
                if (source == NestedScrollSource.UserInput && cur != 0f) {
                    // 往回拉时优先消费弹性位移
                    if ((cur > 0f && available.y < 0f) || (cur < 0f && available.y > 0f)) {
                        val next = if (cur > 0f) (cur + available.y).coerceAtLeast(0f) else (cur + available.y).coerceAtMost(0f)
                        val consumedY = next - cur
                        scope.launch { overscrollY.snapTo(next) }
                        return Offset(0f, consumedY)
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    val cur = overscrollY.value
                    // 橡皮筋阻尼：拉得越远阻力越大
                    val resistance = 1f / (1f + abs(cur) / (maxPullPx * 0.72f))
                    val delta = available.y * 0.46f * resistance
                    val next = (cur + delta).coerceIn(-maxPullPx, maxPullPx)
                    scope.launch { overscrollY.snapTo(next) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (overscrollY.value != 0f) {
                    scope.launch {
                        overscrollY.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = 0.62f,
                                stiffness = 310f,
                            ),
                        )
                    }
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (overscrollY.value != 0f) {
                    scope.launch {
                        overscrollY.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = 0.62f,
                                stiffness = 310f,
                            ),
                        )
                    }
                }
                return Velocity.Zero
            }
        }
    }

    CompositionLocalProvider(LocalOverscrollFactory provides null) {
        Box(
            modifier = modifier
                .nestedScroll(connection)
                .graphicsLayer {
                    val y = overscrollY.value
                    translationY = y
                    if (abs(y) > 0.5f) {
                        transformOrigin = TransformOrigin(0.5f, if (y > 0f) 0f else 1f)
                        scaleY = 1f + (abs(y) / (maxPullPx * 18f)).coerceAtMost(0.045f)
                    }
                },
            content = content,
        )
    }
}

/**
 * 弹窗与页面区块的微错峰节奏入场：
 * 轻快克制（40–45ms 错峰），让弹层与首页卡片显得有呼吸、有秩序。
 */
@Composable
fun StaggeredReveal(
    index: Int,
    modifier: Modifier = Modifier,
    stepDelayMs: Int = 42,
    offsetDp: Dp = 14.dp,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    val offsetPx = with(LocalDensity.current) { offsetDp.toPx() }

    LaunchedEffect(Unit) {
        if (index > 0) delay((index * stepDelayMs).toLong())
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = 430f,
            ),
        )
    }

    Box(
        modifier = modifier.graphicsLayer {
            val p = progress.value
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * offsetPx
            val s = 0.975f + 0.025f * p
            scaleX = s
            scaleY = s
        },
    ) {
        content()
    }
}

/**
 * 液态玻璃 + 果冻滑动底部切换条（Liquid Glass Jelly Dock）：
 * - 多层光学玻璃舱体 + 顶部镜面折射亮边；
 * - 内部液态果冻水滴滑块：点击或直接手指左右拖拽切换，滑动瞬间水平拉伸、落稳时 Q 弹回弹；
 * - 跨过中点与点击时触发细腻触觉反馈。
 */
@Composable
fun LiquidGlassDock(
    selectedIndex: Int,
    labels: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKbColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val count = labels.size.coerceAtLeast(2)

    val pillPos = remember { Animatable(selectedIndex.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var dragSpeed by remember { mutableFloatStateOf(0f) }
    var lastHapticIndex by remember { mutableStateOf(selectedIndex) }

    LaunchedEffect(selectedIndex) {
        if (!dragging) {
            pillPos.animateTo(
                targetValue = selectedIndex.toFloat(),
                animationSpec = spring(
                    dampingRatio = 0.50f,
                    stiffness = 340f,
                ),
            )
            lastHapticIndex = selectedIndex
        }
    }

    val outerShape = RoundedCornerShape(999.dp)
    val outerHeight = 52.dp
    val pad = 5.dp

    // 根据滑块偏离整数格的程度 + 拖拽速度，算出“果冻拉伸能量”
    val current = pillPos.value
    val fractional = abs(current - current.roundToInt()) // 0 at rest, 0.5 mid-flight
    val velocityBoost = (abs(pillPos.velocity) / 14f).coerceIn(0f, 0.35f)
    val dragBoost = (abs(dragSpeed) / 45f).coerceIn(0f, 0.25f)
    val jellyEnergy = (sin(fractional * Math.PI).toFloat() * 0.85f + velocityBoost + dragBoost).coerceIn(0f, 1f)

    val stretchX = 1f + jellyEnergy * 0.16f
    val squishY = 1f - jellyEnergy * 0.11f

    val glassTop = if (colors.dark) Color(0xE6222D45) else Color(0xF5FFFFFF)
    val glassBot = if (colors.dark) Color(0xF2121928) else Color(0xF0EDF2FA)
    val specularTop = if (colors.dark) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.95f)
    val specularBot = if (colors.dark) Color.White.copy(alpha = 0.06f) else Color(0xFF94A3B8).copy(alpha = 0.22f)

    BoxWithConstraints(
        modifier = modifier
            .width(236.dp)
            .height(outerHeight)
            .shadow(
                elevation = 22.dp,
                shape = outerShape,
                ambientColor = colors.accent.copy(alpha = if (colors.dark) 0.45f else 0.22f),
                spotColor = Color.Black.copy(alpha = if (colors.dark) 0.65f else 0.22f),
            )
            .clip(outerShape)
            .background(Brush.verticalGradient(listOf(glassTop, glassBot)))
            .pointerInput(count) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        dragSpeed = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val slotW = (size.width - pad.toPx() * 2) / count.toFloat()
                        if (slotW > 1f) {
                            dragSpeed = dragAmount
                            val target = (pillPos.value + dragAmount / slotW).coerceIn(-0.14f, (count - 1) + 0.14f)
                            scope.launch { pillPos.snapTo(target) }
                            val nearest = target.roundToInt().coerceIn(0, count - 1)
                            if (nearest != lastHapticIndex) {
                                lastHapticIndex = nearest
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
                    onDragEnd = {
                        dragging = false
                        dragSpeed = 0f
                        val target = pillPos.value.roundToInt().coerceIn(0, count - 1)
                        onSelect(target)
                        scope.launch {
                            pillPos.animateTo(
                                targetValue = target.toFloat(),
                                animationSpec = spring(dampingRatio = 0.48f, stiffness = 340f),
                            )
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        dragSpeed = 0f
                        scope.launch {
                            pillPos.animateTo(
                                targetValue = selectedIndex.toFloat(),
                                animationSpec = spring(dampingRatio = 0.55f, stiffness = 360f),
                            )
                        }
                    },
                )
            }
            .pointerInput(count) {
                detectTapGestures { offset ->
                    val idx = ((offset.x / size.width) * count).toInt().coerceIn(0, count - 1)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(idx)
                }
            },
    ) {
        val innerW = maxWidth - pad * 2
        val itemW = innerW / count
        val density = LocalDensity.current

        // 外层液态玻璃高光折射边
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.height / 2f
            // 顶部高光反光层
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (colors.dark) 0.10f else 0.55f),
                    0.48f to Color.Transparent,
                ),
                topLeft = Offset(2.dp.toPx(), 1.dp.toPx()),
                size = Size(size.width - 4.dp.toPx(), size.height * 0.5f),
                cornerRadius = CornerRadius(r, r),
            )
            // 玻璃棱线描边（上亮下暗模拟真实曲面折射）
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(specularTop, specularBot)),
                topLeft = Offset(0.75.dp.toPx(), 0.75.dp.toPx()),
                size = Size(size.width - 1.5.dp.toPx(), size.height - 1.5.dp.toPx()),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = 1.25.dp.toPx()),
            )
        }

        // 流动的果冻液态水滴滑块
        val offsetPx = with(density) { (pad + itemW * current).toPx() }
        val pillShape = RoundedCornerShape(999.dp)
        val pillTop = if (colors.dark) Color(0xFF4C82FB) else Color(0xFF1A2234)
        val pillBot = if (colors.dark) Color(0xFF2B5CD9) else Color(0xFF0D111A)

        Box(
            modifier = Modifier
                .padding(vertical = pad)
                .offset { IntOffset(offsetPx.roundToInt(), 0) }
                .width(itemW)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = stretchX
                    scaleY = squishY
                }
                .shadow(
                    elevation = 10.dp,
                    shape = pillShape,
                    ambientColor = if (colors.dark) colors.accent.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.35f),
                    spotColor = if (colors.dark) colors.accent.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.35f),
                )
                .clip(pillShape)
                .background(Brush.verticalGradient(listOf(pillTop, pillBot))),
        ) {
            // 液态水滴内部镜面弧光
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = size.height / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (colors.dark) 0.36f else 0.24f),
                        0.55f to Color.Transparent,
                    ),
                    topLeft = Offset(2.dp.toPx(), 1.dp.toPx()),
                    size = Size(size.width - 4.dp.toPx(), size.height * 0.52f),
                    cornerRadius = CornerRadius(r, r),
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (colors.dark) 0.42f else 0.26f),
                            Color.White.copy(alpha = 0.04f),
                        ),
                    ),
                    topLeft = Offset(0.6.dp.toPx(), 0.6.dp.toPx()),
                    size = Size(size.width - 1.2.dp.toPx(), size.height - 1.2.dp.toPx()),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }

        // 文字层（随水滴位置实时插值字色与轻微呼吸放大）
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
        ) {
            labels.forEachIndexed { idx, text ->
                val proximity = (1f - abs(current - idx)).coerceIn(0f, 1f)
                val activeColor = Color.White
                val idleColor = colors.muted
                val textColor by animateColorAsState(
                    targetValue = if (proximity > 0.5f) activeColor else idleColor,
                    animationSpec = tween(160),
                    label = "dockTxt$idx",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = text,
                        fontSize = 14.sp,
                        fontWeight = if (proximity > 0.5f) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        modifier = Modifier.graphicsLayer {
                            val s = 0.96f + 0.05f * proximity
                            scaleX = s
                            scaleY = s
                        },
                    )
                }
            }
        }
    }
}

/**
 * 轻量级果冻分段选择器：用于“提前提醒时间（5/10/15/20/30分）”与“不得翘课范围二选一”。
 */
@Composable
fun JellySegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accentActive: Boolean = false,
    dangerActive: Boolean = false,
) {
    val colors = LocalKbColors.current
    val haptic = LocalHapticFeedback.current
    val count = options.size.coerceAtLeast(1)
    val pos = remember { Animatable(selectedIndex.toFloat()) }

    LaunchedEffect(selectedIndex) {
        pos.animateTo(
            targetValue = selectedIndex.toFloat(),
            animationSpec = spring(dampingRatio = 0.56f, stiffness = 380f),
        )
    }

    val frac = abs(pos.value - pos.value.roundToInt())
    val stretchX = 1f + sin(frac * Math.PI).toFloat() * 0.14f
    val squishY = 1f - sin(frac * Math.PI).toFloat() * 0.08f
    val outerShape = RoundedCornerShape(13.dp)
    val innerShape = RoundedCornerShape(10.dp)
    val pad = 3.dp

    val pillBg = when {
        dangerActive -> colors.must
        accentActive -> colors.accent
        else -> colors.surface
    }
    val activeText = if (dangerActive || accentActive) Color.White else colors.text

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(outerShape)
            .background(colors.surfaceSubtle)
            .border(1.dp, colors.border, outerShape)
            .padding(pad),
    ) {
        val itemW = maxWidth / count
        val density = LocalDensity.current
        val offsetPx = with(density) { (itemW * pos.value).toPx() }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetPx.roundToInt(), 0) }
                .width(itemW)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = stretchX
                    scaleY = squishY
                }
                .shadow(
                    elevation = 4.dp,
                    shape = innerShape,
                    ambientColor = Color.Black.copy(alpha = if (colors.dark) 0.4f else 0.14f),
                    spotColor = Color.Black.copy(alpha = if (colors.dark) 0.4f else 0.14f),
                )
                .clip(innerShape)
                .background(pillBg),
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, label ->
                val active = idx == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(idx)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 12.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) activeText else colors.muted,
                        maxLines = 1,
                        style = TabNumStyle,
                    )
                }
            }
        }
    }
}

/**
 * 精致弹簧玻璃确认弹窗：替代生硬瞬现的系统 AlertDialog。
 */
@Composable
fun SpringConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String = "取消",
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalKbColors.current
    val anim = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        anim.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.64f, stiffness = 420f),
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val p = anim.value
        val shape = RoundedCornerShape(24.dp)
        Column(
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .widthIn(max = 360.dp)
                .graphicsLayer {
                    alpha = p.coerceIn(0f, 1f)
                    val s = 0.88f + 0.12f * p
                    scaleX = s
                    scaleY = s
                    translationY = (1f - p) * 28f
                }
                .shadow(
                    elevation = 24.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.35f),
                    spotColor = Color.Black.copy(alpha = 0.35f),
                )
                .clip(shape)
                .background(colors.surface)
                .border(1.dp, colors.border, shape)
                .padding(22.dp),
        ) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.text,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = body,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = colors.muted,
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceSubtle)
                        .bouncyClick(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = dismissText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.text,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isDestructive) colors.must else colors.dockActiveBg)
                        .bouncyClick(onClick = onConfirm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = confirmText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDestructive) Color.White else colors.dockActiveInk,
                    )
                }
            }
        }
    }
}
