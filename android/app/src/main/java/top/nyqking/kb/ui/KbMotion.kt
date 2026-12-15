package top.nyqking.kb.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import kotlinx.coroutines.Job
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
 * 多卡片级联惯性弹性状态（类似 OriginOS / HyperOS / iOS 通知卡片）：
 * - overscrollY：顶部下拉（> 0）或底部上拉（< 0）时的越界拉力；
 * - scrollImpulse：正常上下滑动时的瞬时惯性冲量，让每张卡片滑动中也有微弱分离与追随感；
 * - lastPullSign：记录最后一次拉动方向，保证松手回弹时按正确先后顺序依次弹回。
 */
@Stable
class ElasticScrollState {
    var overscrollY by mutableFloatStateOf(0f)
        internal set
    var scrollImpulse by mutableFloatStateOf(0f)
        internal set
    var isDraggingEdge by mutableStateOf(false)
        internal set
    var lastPullSign by mutableFloatStateOf(1f)
        internal set
}

val LocalElasticScrollState = compositionLocalOf<ElasticScrollState?> { null }

/**
 * 级联惯性弹性滚动容器：
 * 配合内部每个矩形区块使用 [ElasticCard]，在顶部下拉、底部上拉以及快速上下滚动时，
 * 各个矩形卡片之间会像有真实质量与弹簧相连一样依次分开、错层流动，并在松手后按波浪顺序依次弹性回位。
 */
@Composable
fun ElasticOverscrollBox(
    modifier: Modifier = Modifier,
    maxPullDp: Dp = 128.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val maxPullPx = with(density) { maxPullDp.toPx() }
    val maxImpulsePx = with(density) { 18.dp.toPx() }
    val state = remember { ElasticScrollState() }
    val overscrollAnim = remember { Animatable(0f) }
    var impulseDecayJob by remember { mutableStateOf<Job?>(null) }

    fun releaseEdge() {
        state.isDraggingEdge = false
        if (abs(state.overscrollY) > 0.5f) {
            scope.launch {
                overscrollAnim.snapTo(state.overscrollY)
                overscrollAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.64f, stiffness = 320f),
                ) {
                    state.overscrollY = value
                }
            }
        }
    }

    fun scheduleImpulseDecay() {
        impulseDecayJob?.cancel()
        impulseDecayJob = scope.launch {
            delay(55)
            state.scrollImpulse = 0f
        }
    }

    val connection = remember(maxPullPx, maxImpulsePx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val cur = state.overscrollY
                if (source == NestedScrollSource.UserInput && cur != 0f && available.y != 0f) {
                    // 往回拉时先平滑收回越界弹性
                    if ((cur > 0f && available.y < 0f) || (cur < 0f && available.y > 0f)) {
                        val next = if (cur > 0f) (cur + available.y).coerceAtLeast(0f) else (cur + available.y).coerceAtMost(0f)
                        val consumedY = next - cur
                        state.overscrollY = next
                        if (next == 0f) state.isDraggingEdge = false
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
                // 1. 正常列表滚动时注入柔和的惯性冲量，让相邻矩形随滑动轻微拉开间距
                if (abs(consumed.y) > 0.5f && state.overscrollY == 0f) {
                    val push = (consumed.y * 0.24f).coerceIn(-maxImpulsePx, maxImpulsePx)
                    state.scrollImpulse = (state.scrollImpulse * 0.55f + push * 0.45f)
                        .coerceIn(-maxImpulsePx, maxImpulsePx)
                    state.lastPullSign = if (consumed.y > 0f) 1f else -1f
                    scheduleImpulseDecay()
                }

                // 2. 触达顶部或底部后继续拖拉：触发强橡皮筋越界拉力，驱动卡片明显分开
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    state.isDraggingEdge = true
                    state.scrollImpulse = 0f
                    val cur = state.overscrollY
                    val resistance = 1f / (1f + abs(cur) / (maxPullPx * 0.68f))
                    val delta = available.y * 0.52f * resistance
                    val next = (cur + delta).coerceIn(-maxPullPx, maxPullPx)
                    state.overscrollY = next
                    if (next != 0f) state.lastPullSign = if (next > 0f) 1f else -1f
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                releaseEdge()
                if (abs(available.y) > 250f) {
                    val kick = (available.y / 240f).coerceIn(-maxImpulsePx, maxImpulsePx)
                    state.scrollImpulse = kick
                    state.lastPullSign = if (kick > 0f) 1f else -1f
                    scheduleImpulseDecay()
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                releaseEdge()
                scheduleImpulseDecay()
                return Velocity.Zero
            }
        }
    }

    CompositionLocalProvider(
        LocalOverscrollFactory provides null,
        LocalElasticScrollState provides state,
    ) {
        Box(
            modifier = modifier.nestedScroll(connection),
            content = content,
        )
    }
}

/**
 * 级联惯性卡片包装器：
 * 放在 [ElasticOverscrollBox] 内的每一个矩形区块都套上它，传入顺序 [index] 和总区块数 [totalCount]：
 * - 顶部下拉时：index 越大的矩形往下拉得越远 → 相邻矩形之间肉眼可见地逐个拉开空隙；
 * - 底部上拉时：靠近顶部的矩形往上推得越远 → 相邻矩形从下往上逐个拉开空隙；
 * - 松手回弹时：每个矩形拥有略微递减的弹簧刚度，因此会像有惯性一样「一个接一个」依次弹性归位！
 */
@Composable
fun ElasticCard(
    index: Int,
    totalCount: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state = LocalElasticScrollState.current
    val safeCount = totalCount.coerceAtLeast(1)
    val clampedIdx = index.coerceIn(0, safeCount - 1)
    val fromBottom = (safeCount - 1 - clampedIdx).coerceAtLeast(0)

    val pull = state?.overscrollY ?: 0f
    val impulse = state?.scrollImpulse ?: 0f
    val dragging = state?.isDraggingEdge ?: false
    val pullSign = state?.lastPullSign ?: 1f

    // 关键物理保证：无论拉哪个方向或顺滑滚动，相邻卡片的位移都严格保持「拉大间距」，绝不互相重叠！
    val targetY = when {
        pull > 0.2f -> {
            // 顶部下拉：越靠下的卡片位移越大 -> 卡片依次分开下滑
            val factor = 0.26f + clampedIdx * 0.28f
            pull * factor
        }
        pull < -0.2f -> {
            // 底部上拉：越靠上的卡片位移越大 -> 卡片依次分开上滑
            val factor = 0.26f + fromBottom * 0.28f
            pull * factor
        }
        impulse > 0.2f -> {
            // 手指向下快速滑动（内容往下跑）：下方卡片轻带惯性延迟向下张开
            impulse * (0.18f + clampedIdx * 0.22f)
        }
        impulse < -0.2f -> {
            // 手指向上快速滑动（内容往上跑）：上方卡片轻带惯性延迟向上张开
            impulse * (0.18f + fromBottom * 0.22f)
        }
        else -> 0f
    }

    // 波浪先后次序：下拉时由上往下依次传递，上拉时由下往上依次传递
    val waveOrder = if (pullSign >= 0f) clampedIdx else fromBottom
    val stiffness = if (dragging) {
        (760f - waveOrder * 82f).coerceAtLeast(240f)
    } else {
        (385f - waveOrder * 38f).coerceAtLeast(155f)
    }
    val damping = if (dragging) {
        0.78f
    } else {
        (0.58f - waveOrder * 0.022f).coerceAtLeast(0.45f)
    }

    val animatedY by animateFloatAsState(
        targetValue = targetY,
        animationSpec = spring(
            dampingRatio = damping,
            stiffness = stiffness,
        ),
        label = "elasticCard$index",
    )

    Box(
        modifier = modifier.graphicsLayer {
            translationY = animatedY
        },
    ) {
        content()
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
 * - 支持三种完全打通的切换方式：点击 Tab、直接左右拖拽切换条、以及全屏左右滑动 HorizontalPager 实时联动！
 * - 滑动瞬间水滴自动水平拉长（stretchX / squishY），落稳时 Q 弹果冻回弹；
 * - 跨过中点与点击时触发细腻触觉反馈。
 */
@Composable
fun LiquidGlassDock(
    selectedIndex: Int,
    labels: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    // 传函数而不是数值：调用方（KbApp）不在组合阶段读 pager 进度，滑屏时整页不必每帧重组
    externalProgress: (() -> Float)? = null,
    // 玻璃透过去看到的页面；为 null（Android 11 及以下）时画不透明的老样式
    backdrop: GlassBackdrop? = null,
) {
    val colors = LocalKbColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val count = labels.size.coerceAtLeast(2)

    val pillPos = remember { Animatable(selectedIndex.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var dragSpeed by remember { mutableFloatStateOf(0f) }
    var lastHapticIndex by remember { mutableStateOf(selectedIndex) }

    // 与全屏 HorizontalPager 实时联动（除非手指正在直接拖 Dock）
    val readExternal by rememberUpdatedState(externalProgress)
    val hasExternal = externalProgress != null
    LaunchedEffect(hasExternal, dragging) {
        if (dragging || !hasExternal) return@LaunchedEffect
        snapshotFlow { readExternal?.invoke() }.collect { p ->
            if (p == null) return@collect
            val clamped = p.coerceIn(0f, (count - 1).toFloat())
            pillPos.snapTo(clamped)
            val nearest = clamped.roundToInt().coerceIn(0, count - 1)
            if (nearest != lastHapticIndex) {
                lastHapticIndex = nearest
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    // 没有 externalProgress 时，走纯果冻弹簧动画
    LaunchedEffect(selectedIndex) {
        if (!dragging && externalProgress == null) {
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
    val outerHeight = 48.dp
    val pad = 2.5.dp

    val external = readExternal
    val current = if (!dragging && external != null) {
        external().coerceIn(-0.08f, (count - 1) + 0.08f)
    } else {
        pillPos.value
    }
    val fractional = abs(current - current.roundToInt()).coerceIn(0f, 0.5f)
    val velocityBoost = (abs(pillPos.velocity) / 14f).coerceIn(0f, 0.35f)
    val dragBoost = (abs(dragSpeed) / 45f).coerceIn(0f, 0.25f)
    val jellyEnergy = (sin(fractional * Math.PI).toFloat() * 0.92f + velocityBoost + dragBoost).coerceIn(0f, 1f)

    // 保留横向拉伸和浮起感，纵向形变留在窄边框内。
    val lift = 1f + jellyEnergy * 0.13f
    val stretchX = (1f + jellyEnergy * 0.17f) * lift
    val squishY = (1f - jellyEnergy * 0.12f) * lift

    // 玻璃参数按 0.05 一档取整：动画中不必每帧都重建 RenderEffect
    val e = (jellyEnergy * 20f).roundToInt() / 20f
    val barLens = rememberGlassLens()
    val pillLens = rememberGlassLens()
    // 只录底栏玻璃，文字最后绘制，避免移动的折射边缘切开字形。
    val barBackdrop = rememberGlassBackdrop()
    val glassOn = backdrop != null && barLens != null && pillLens != null && barBackdrop != null
    // Android 13+ 的菲涅尔、高光、焦散和着色都在着色器里算；12 只有模糊，由 Compose 光学层补上
    val shaderOn = glassOn && glassShaderSupported
    val density = LocalDensity.current
    val oled = colors.dark && colors.bg == Color.Black
    val accent = colors.accent
    // 深色下玻璃边缘是清澈的冷白，带一点主题色的折射辉光
    val rimColor = if (colors.dark) lerp(Color(0xFFEAF2FF), accent, 0.18f) else Color.White
    val causticColor = lerp(accent, Color.White, if (colors.dark) 0.45f else 0.55f)

    val barParams = remember(density, colors) {
        with(density) {
            GlassParams(
                blurPx = 1.5.dp.toPx(),
                saturation = 1.15f,
                // 折射集中在边缘，中心保留课表原有的文字和色块。
                refractionHeightPx = 14.dp.toPx(),
                refractionAmountPx = 17.dp.toPx(),
                magnify = 0.015f,
                dispersionPx = 0.55.dp.toPx(),
                tint = when {
                    oled -> Color(0xFF05070C).copy(alpha = 0.18f)
                    colors.dark -> Color(0xFF141C2C).copy(alpha = 0.15f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
                rimColor = rimColor,
                rimStrength = if (colors.dark) 0.70f else 0.95f,
                causticColor = causticColor,
                causticStrength = if (colors.dark) 0.12f else 0.10f,
                edgeShade = if (colors.dark) 0.06f else 0.15f,
            )
        }
    }
    // 滑块是一整块凸面水滴：整块都弯（refractionHeight 取到半高），中心放大、边缘折射、径向色散；
    // 拖动 / 滑屏时放大、折射、色散一起加强，着色变淡
    val pillParams = with(density) {
        GlassParams(
            blurPx = 0f,
            saturation = 1.12f,
            refractionHeightPx = 100.dp.toPx(),
            refractionAmountPx = (8f + 5f * e).dp.toPx(),
            magnify = 0.105f + 0.08f * e,
            dispersionPx = (0.65f + 1.1f * e).dp.toPx(),
            tint = accent.copy(alpha = (if (colors.dark) 0.10f else 0.04f) * (1f - 0.5f * e)),
            rimColor = rimColor,
            rimStrength = if (colors.dark) 0.95f else 1f,
            causticColor = causticColor,
            causticStrength = (if (colors.dark) 0.30f else 0.22f) + 0.15f * e,
            edgeShade = if (colors.dark) 0.04f else 0.16f,
        )
    }

    // Android 12 只有模糊没有着色器，薄膜用 Compose 叠；11 及以下没有模糊，用不透明度更高的渐变
    val barFilm = when {
        shaderOn -> Modifier
        glassOn -> Modifier.background(barParams.tint)
        else -> Modifier.background(
            Brush.verticalGradient(
                if (colors.dark) listOf(Color(0xE6222D45), Color(0xF2121928))
                else listOf(Color(0xF5FFFFFF), Color(0xF0EDF2FA)),
            ),
        )
    }
    val labelShadow = remember(density, colors.dark, glassOn) {
        if (glassOn) Shadow(
            color = if (colors.dark) Color.Black.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.85f),
            blurRadius = with(density) { 1.5.dp.toPx() },
        ) else null
    }

    BoxWithConstraints(
        modifier = modifier
            .width(if (count >= 3) 288.dp else 236.dp)
            .height(outerHeight)
            .shadow(
                elevation = 9.dp,
                shape = outerShape,
                clip = false,
                ambientColor = colors.accent.copy(alpha = if (colors.dark) 0.45f else 0.22f),
                spotColor = Color.Black.copy(alpha = if (colors.dark) 0.65f else 0.22f),
            )
            .pointerInput(count) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        dragSpeed = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val slotW = (size.width - pad.roundToPx() * 2) / count.toFloat()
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
                        val target = pillPos.value.roundToInt().coerceIn(0, count - 1)
                        dragging = false
                        dragSpeed = 0f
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
                    val inset = pad.roundToPx()
                    val slotW = (size.width - inset * 2).coerceAtLeast(1) / count.toFloat()
                    val idx = ((offset.x - inset) / slotW).toInt().coerceIn(0, count - 1)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(idx)
                }
            },
    ) {
        // 与 Row 的 padding 使用相同的整像素边距，左右两端保持等宽。
        val insetPx = with(density) { pad.roundToPx() }
        val innerPx = (constraints.maxWidth - insetPx * 2).coerceAtLeast(0)
        val slotPx = innerPx / count.toFloat()
        val pillPx = slotPx.roundToInt()
        val itemW = with(density) { pillPx.toDp() }

        Box(
            modifier = Modifier
                .matchParentSize()
                .glassBackdropSource(if (glassOn) barBackdrop else null, Color.Transparent)
                .clip(outerShape)
                .liquidGlass(backdrop, barLens) { barParams }
                .then(barFilm),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (shaderOn) {
                    drawGlassHairline(colors.dark)
                } else {
                    drawGlassOptics(colors.dark, accent, rim = 0.75f, caustic = if (colors.dark) 0.10f else 0.08f)
                }
            }
        }

        // 拉伸以中心为轴。拖到两端时把多出的半宽让到内侧，不裁掉圆头和高光。
        val travelPx = innerPx - pillPx
        val overhang = minOf(pillPx * (stretchX - 1f), travelPx.toFloat()) / 2f
        val offsetPx = insetPx + (travelPx * current / (count - 1)).coerceIn(overhang, travelPx - overhang)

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
                    elevation = (1.5f + 6f * e).dp,
                    shape = outerShape,
                    ambientColor = if (colors.dark) colors.accent.copy(alpha = 0.5f) else Color.Black.copy(alpha = 0.14f),
                    spotColor = if (colors.dark) colors.accent.copy(alpha = 0.5f) else Color.Black.copy(alpha = 0.18f),
                )
                .clip(outerShape)
                .liquidGlass(backdrop, pillLens, overlay = barBackdrop) { pillParams }
                .then(
                    when {
                        shaderOn -> Modifier
                        // Android 12：在底栏上只叠一层极淡的主题色
                        glassOn -> Modifier.background(pillParams.tint)
                        // Android 11 及以下：不透明底栏上的一颗浅色主题色水滴
                        else -> Modifier.background(
                            Brush.verticalGradient(
                                listOf(
                                    colors.accent.copy(alpha = if (colors.dark) 0.34f else 0.16f),
                                    colors.accent.copy(alpha = if (colors.dark) 0.24f else 0.10f),
                                ),
                            ),
                        )
                    },
                ),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (shaderOn) {
                    drawGlassHairline(colors.dark)
                } else {
                    drawGlassOptics(colors.dark, accent, rim = 1f, caustic = (if (colors.dark) 0.26f else 0.20f) + 0.12f * e)
                }
            }
        }

        Row(modifier = Modifier.fillMaxSize().padding(pad)) {
            labels.forEachIndexed { idx, text ->
                val proximity = (1f - abs(current - idx)).coerceIn(0f, 1f)
                val activeColor = if (colors.dark) lerp(colors.accent, Color.White, 0.35f) else colors.accent
                val idleColor = lerp(colors.muted, if (colors.dark) Color.White else Color.Black, 0.18f)
                val textColor by animateColorAsState(
                    targetValue = if (proximity > 0.5f) activeColor else idleColor,
                    animationSpec = tween(140),
                    label = "dockTxt$idx",
                )
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = text,
                        fontSize = 14.sp,
                        maxLines = 1,
                        fontWeight = if (proximity > 0.5f) FontWeight.Bold else FontWeight.SemiBold,
                        style = androidx.compose.material3.LocalTextStyle.current.copy(shadow = labelShadow),
                        color = textColor,
                        modifier = Modifier.graphicsLayer {
                            // 保留透镜中央的放大感，字形不随水滴拉长。
                            val s = 0.96f + (if (shaderOn) 0.16f else 0.05f) * proximity
                            scaleX = s
                            scaleY = s
                        },
                    )
                }
            }
        }
    }
}

/** 外缘接住顶光，内缘留一道较弱的底部反光；中间的明暗过渡由着色器计算。 */
private fun DrawScope.drawGlassHairline(dark: Boolean) {
    val r = size.height / 2f
    fun highlight(inset: Float, width: Float, top: Color, bottom: Color) {
        drawRoundRect(
            brush = Brush.verticalGradient(0f to top, 0.52f to Color.Transparent, 1f to bottom),
            topLeft = Offset(inset, inset),
            size = Size(size.width - inset * 2, size.height - inset * 2),
            cornerRadius = CornerRadius(r - inset, r - inset),
            style = Stroke(width = width),
        )
    }
    highlight(
        0.4.dp.toPx(), 0.8.dp.toPx(),
        Color.White.copy(alpha = if (dark) 0.48f else 0.92f),
        if (dark) Color.White.copy(alpha = 0.18f) else Color(0xFF617391).copy(alpha = 0.36f),
    )
    highlight(
        1.4.dp.toPx(), 0.45.dp.toPx(),
        Color.White.copy(alpha = if (dark) 0.18f else 0.46f),
        Color.White.copy(alpha = if (dark) 0.26f else 0.64f),
    )
}

/**
 * Android 12 及以下没有着色器时的多层光学玻璃：左上掠射柔光、底部焦散回光、
 * 上亮下暗的菲涅尔边缘和内侧一圈更宽更淡的厚度光，代替原来那块上半截白色贴片。
 */
private fun DrawScope.drawGlassOptics(dark: Boolean, accent: Color, rim: Float, caustic: Float) {
    val w = size.width
    val h = size.height
    val r = h / 2f
    drawRect(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = (if (dark) 0.08f else 0.12f) * rim),
            1f to Color.Transparent,
            center = Offset(w * 0.36f, -h * 0.15f),
            radius = maxOf(w * 0.55f, h),
        ),
    )
    drawRect(
        brush = Brush.radialGradient(
            0f to lerp(accent, Color.White, 0.5f).copy(alpha = caustic),
            1f to Color.Transparent,
            center = Offset(w * 0.5f, h * 1.05f),
            radius = w * 0.42f,
        ),
    )
    val inner = 1.2.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = (if (dark) 0.10f else 0.22f) * rim),
            0.5f to Color.Transparent,
            1f to Color.White.copy(alpha = (if (dark) 0.06f else 0.14f) * rim),
        ),
        topLeft = Offset(inner, inner),
        size = Size(w - inner * 2, h - inner * 2),
        cornerRadius = CornerRadius(r - inner, r - inner),
        style = Stroke(width = 2.dp.toPx()),
    )
    val edge = 0.5.dp.toPx()
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = (if (dark) 0.50f else 0.95f) * rim),
            0.55f to Color.White.copy(alpha = (if (dark) 0.10f else 0.30f) * rim),
            1f to if (dark) Color.White.copy(alpha = 0.22f * rim) else Color(0xFF94A3B8).copy(alpha = 0.32f * rim),
        ),
        topLeft = Offset(edge, edge),
        size = Size(w - edge * 2, h - edge * 2),
        cornerRadius = CornerRadius(r - edge, r - edge),
        style = Stroke(width = 1.dp.toPx()),
    )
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
                    translationY = (1f - p) * 28.dp.toPx()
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
