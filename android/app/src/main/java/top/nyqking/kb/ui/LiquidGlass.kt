package top.nyqking.kb.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize

/*
 * 液态玻璃：把底下的内容录成一层，在玻璃的位置重画一遍，再整块当成一片有厚度的凸面透镜来渲染。
 *
 * 做法参考 Kyant0/AndroidLiquidGlass（Backdrop 库，Apache-2.0，Copyright 2025 Kyant）：
 * 背景录层 + RenderEffect 的思路，以及下面的圆角矩形 SDF 折射都改编自它。
 * 没有直接引入那个库：它要求 Kotlin 2.3+ 和更新的 Compose，会把整个项目的依赖一起抬高。
 *
 * 分级降级：
 * - Android 13+：模糊 + 提饱和 + 整块曲面透镜（中心放大、边缘折射、色散）+ 着色器里算的
 *   菲涅尔边缘、掠射高光、底部焦散和薄膜着色
 * - Android 12：只有模糊和提饱和，光学层由调用方用 Compose 叠画（[glassShaderSupported] 为 false）
 * - Android 11 及以下：不录背景，调用方画半透明玻璃质感
 */

/** 能被玻璃“透过去看到”的一层内容（页面，或者底栏本身） */
@Stable
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var coordinates: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())
}

/** 一块玻璃自己的离屏层和着色器缓存 */
@Stable
class GlassLens internal constructor(internal val layer: GraphicsLayer) {
    internal var coordinates: LayoutCoordinates? by mutableStateOf(null, neverEqualPolicy())
    private var shader: Any? = null
    private var lastKey: GlassParams? = null
    private var lastSize: IntSize = IntSize.Zero

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun lensShader(): RuntimeShader =
        (shader as? RuntimeShader) ?: RuntimeShader(LIQUID_GLASS_SHADER).also { shader = it }

    /** 参数和尺寸都没变时沿用上一次的 RenderEffect，避免每帧重建 */
    internal fun needsEffect(params: GlassParams, size: IntSize): Boolean {
        if (params == lastKey && size == lastSize) return false
        lastKey = params
        lastSize = size
        return true
    }
}

/**
 * 一块液态玻璃的光学参数。调用方应把会随动画变化的量先量化，参数没变就不会重建 RenderEffect。
 *
 * @param blurPx 模糊半径
 * @param saturation 提饱和，1 为不变；玻璃后面的颜色更鲜亮是液态玻璃的关键观感
 * @param refractionHeightPx 曲面从边缘往里延伸多宽；等于短边一半时整块都是弯的（完整的凸透镜）
 * @param refractionAmountPx 边缘把画面往里“拽”多少（越大玻璃越厚）
 * @param magnify 整块透镜中心的放大量，0 为不放大，0.1 约放大 11%
 * @param dispersionPx 色散：红蓝通道沿径向错开的最大像素数，0 关闭
 * @param tint 玻璃薄膜的颜色，alpha 为着色强度（只在 Android 13+ 的着色器里生效）
 * @param rimColor 菲涅尔边缘与掠射高光的颜色
 * @param rimStrength 菲涅尔边缘与高光的强度
 * @param causticColor 底部焦散回光的颜色
 * @param causticStrength 焦散强度
 * @param edgeShade 边缘内侧的厚度阴影（浅色主题里勾出玻璃轮廓）
 */
data class GlassParams(
    val blurPx: Float,
    val saturation: Float = 1f,
    val refractionHeightPx: Float = 0f,
    val refractionAmountPx: Float = 0f,
    val magnify: Float = 0f,
    val dispersionPx: Float = 0f,
    val tint: Color = Color.Transparent,
    val rimColor: Color = Color.White,
    val rimStrength: Float = 0f,
    val causticColor: Color = Color.White,
    val causticStrength: Float = 0f,
    val edgeShade: Float = 0f,
)

/** 当前系统能不能画真正的玻璃（模糊至少需要 Android 12） */
val glassSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** 当前系统能不能跑曲面透镜着色器（AGSL 需要 Android 13）；为 false 时光学层由调用方用 Compose 画 */
val glassShaderSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

@Composable
fun rememberGlassBackdrop(): GlassBackdrop? {
    if (!glassSupported) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

@Composable
fun rememberGlassLens(): GlassLens? {
    if (!glassSupported) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassLens(layer) }
}

/**
 * 把这个元素画的内容同时录进 [backdrop]，供玻璃取用；本身照常显示。
 * [background] 先铺进录层：页面本身多是透明的，不铺底的话玻璃里透明的地方会露出底下没模糊的原图。
 */
fun Modifier.glassBackdropSource(backdrop: GlassBackdrop?, background: Color): Modifier {
    if (backdrop == null) return this
    return this
        .onGloballyPositioned { backdrop.coordinates = it }
        .drawWithContent {
            val layer = backdrop.layer
            layer.record {
                if (background.alpha > 0f) drawRect(background)
                this@drawWithContent.drawContent()
            }
            drawLayer(layer)
        }
}

/**
 * 在元素背后画出透过玻璃看到的 [backdrop]。调用方负责把它裁成胶囊（放在 clip 之后，或自己 clipPath）。
 * [overlay] 会叠在 [backdrop] 上一起被折射：比如滑块透过它看到的不只是页面，还有底栏和底栏上的文字。
 * [params] 在绘制阶段读取，返回 null 时这一帧不画玻璃。
 */
fun Modifier.liquidGlass(
    backdrop: GlassBackdrop?,
    lens: GlassLens?,
    overlay: GlassBackdrop? = null,
    params: () -> GlassParams?,
): Modifier {
    if (backdrop == null || lens == null) return this
    return this
        .onGloballyPositioned { lens.coordinates = it }
        .drawBehind { drawGlass(backdrop, overlay, lens, params()) }
}

private fun DrawScope.drawGlass(backdrop: GlassBackdrop, overlay: GlassBackdrop?, lens: GlassLens, params: GlassParams?) {
    if (params == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val mine = lens.coordinates ?: return
    if (!mine.isAttached) return
    val base = placementIn(backdrop, mine, size.width, size.height) ?: return
    val top = overlay?.let { placementIn(it, mine, size.width, size.height) }
    val intSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
    val layer = lens.layer
    layer.record(intSize) {
        drawPlaced(backdrop, base)
        if (overlay != null && top != null) drawPlaced(overlay, top)
    }
    if (lens.needsEffect(params, intSize)) {
        layer.renderEffect = buildEffect(lens, params, size.width, size.height)?.asComposeRenderEffect()
    }
    drawLayer(layer)
}

/** 玻璃中心在 [GlassBackdrop] 坐标里的位置，以及玻璃自身被 graphicsLayer 缩放的倍数 */
private class Placement(val center: Offset, val scaleX: Float, val scaleY: Float)

private fun placementIn(source: GlassBackdrop, mine: LayoutCoordinates, w: Float, h: Float): Placement? {
    val coords = source.coordinates ?: return null
    if (!coords.isAttached) return null
    val c = Offset(w / 2f, h / 2f)
    return try {
        val center = coords.localPositionOf(mine, c)
        val sx = if (w > 1f) (coords.localPositionOf(mine, Offset(w, c.y)) - coords.localPositionOf(mine, Offset(0f, c.y))).x / w else 1f
        val sy = if (h > 1f) (coords.localPositionOf(mine, Offset(c.x, h)) - coords.localPositionOf(mine, Offset(c.x, 0f))).y / h else 1f
        Placement(center, sx.takeIf { it > 0.05f } ?: 1f, sy.takeIf { it > 0.05f } ?: 1f)
    } catch (_: Exception) {
        Placement(mine.positionInWindow() - coords.positionInWindow() + c, 1f, 1f)
    }
}

/**
 * 把背景画到玻璃自己的坐标里，并抵消玻璃外形的缩放：拖动时水滴拉长、鼓起只改变外形，
 * 透过去看到的仍是它正下方真实的内容；放大多少完全交给着色器的透镜参数。
 */
private fun DrawScope.drawPlaced(source: GlassBackdrop, at: Placement) {
    withTransform({
        translate(size.width / 2f, size.height / 2f)
        scale(1f / at.scaleX, 1f / at.scaleY, pivot = Offset.Zero)
        translate(-at.center.x, -at.center.y)
    }) {
        drawLayer(source.layer)
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun buildEffect(lens: GlassLens, p: GlassParams, w: Float, h: Float): android.graphics.RenderEffect? {
    var effect: android.graphics.RenderEffect? = null
    if (p.saturation != 1f) {
        val matrix = ColorMatrix().apply { setSaturation(p.saturation) }
        effect = android.graphics.RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
    }
    if (p.blurPx > 0.5f) {
        effect = if (effect == null) {
            android.graphics.RenderEffect.createBlurEffect(p.blurPx, p.blurPx, Shader.TileMode.CLAMP)
        } else {
            android.graphics.RenderEffect.createBlurEffect(p.blurPx, p.blurPx, effect, Shader.TileMode.CLAMP)
        }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && p.refractionHeightPx > 0.5f) {
        // 先模糊、提饱和，再整块过透镜和光照
        val glass = lensEffect(lens, p, w, h)
        effect = if (effect == null) glass else android.graphics.RenderEffect.createChainEffect(glass, effect)
    }
    return effect
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun lensEffect(lens: GlassLens, p: GlassParams, w: Float, h: Float): android.graphics.RenderEffect {
    val r = minOf(w, h) / 2f
    val shader = lens.lensShader().apply {
        setFloatUniform("size", w, h)
        setFloatUniform("cornerRadius", r)
        setFloatUniform("refractionHeight", p.refractionHeightPx.coerceIn(1f, r))
        setFloatUniform("refractionAmount", -p.refractionAmountPx)
        setFloatUniform("magnify", p.magnify.coerceIn(0f, 0.5f))
        setFloatUniform("dispersion", p.dispersionPx.coerceAtLeast(0f))
        setFloatUniform("tint", p.tint.red, p.tint.green, p.tint.blue, p.tint.alpha)
        setFloatUniform("rimColor", p.rimColor.red, p.rimColor.green, p.rimColor.blue, p.rimStrength)
        setFloatUniform("causticColor", p.causticColor.red, p.causticColor.green, p.causticColor.blue, p.causticStrength)
        setFloatUniform("edgeShade", p.edgeShade)
    }
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
}

/*
 * 圆角矩形（胶囊）液态玻璃透镜。SDF 与梯度改编自 Kyant0/AndroidLiquidGlass 的 RoundedRectRefraction 着色器。
 *
 *    Copyright 2025 Kyant
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 *    Unless required by applicable law or agreed to in writing, software distributed under the
 *    License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND.
 *
 * 改动：
 * - 不再只在边缘一圈折射：把玻璃当成一整块圆弧截面的凸面体，高度 h 从边缘 0 连续升到中心 1，
 *   中心按 h 放大（凸透镜）、边缘按 1-h 向内折射，整块画面都连续地发生光学形变；
 * - 色散沿归一化的径向连续展开，中心为 0，越靠边越强，没有接缝；
 * - 由高度场求法线，在同一个着色器里算薄膜着色、菲涅尔边缘、左上掠射弧光 + 右下背光、
 *   顶部内侧柔光、底部焦散回光和边缘厚度阴影；
 * - 梯度归一化做了零向量保护，胶囊正中线上不会出现 NaN。
 */
private const val LIQUID_GLASS_SHADER = """
uniform shader content;
uniform float2 size;
uniform float cornerRadius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float magnify;
uniform float dispersion;
uniform float4 tint;
uniform float4 rimColor;
uniform float4 causticColor;
uniform float edgeShade;

float2 safeNormalize(float2 v) {
    float l = length(v);
    return l > 0.0001 ? v / l : float2(0.0);
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * safeNormalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float2 np = p / halfSize;
    float sd = min(sdRoundedRect(p, halfSize, cornerRadius), 0.0);

    // 圆弧截面的高度场：边缘 0，往里连续升高到 1
    float depth = clamp(-sd / refractionHeight, 0.0, 1.0);
    float inv = 1.0 - depth;
    float h = sqrt(max(1.0 - inv * inv, 0.0));
    float rim = 1.0 - h;
    float gradRadius = min(cornerRadius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = safeNormalize(gradSdRoundedRect(p, halfSize, gradRadius));

    // 整块透镜：中心放大，边缘向内折射
    float2 refracted = halfSize + p * (1.0 - magnify * h) + grad * (rim * refractionAmount);

    half4 col;
    if (dispersion > 0.05) {
        // 色散集中在曲面，避开中央的导航文字。
        float2 spread = np * dispersion * inv * inv;
        col = content.eval(refracted);
        col.r = content.eval(refracted + spread).r;
        col.b = content.eval(refracted - spread).b;
    } else {
        col = content.eval(refracted);
    }

    float3 rgb = col.rgb;
    float a = col.a;

    // 薄膜着色：中间略浓、边缘更清，像有厚度的有色玻璃
    rgb = mix(rgb, tint.rgb * a, tint.a * (0.55 + 0.45 * h));

    // 由高度场求法线（屏幕 y 向下），越靠边法线越倾斜
    float slope = inv / max(h, 0.12);
    float3 n = normalize(float3(grad * slope, 1.0));
    float fresnel = pow(1.0 - n.z, 2.4);

    // 光从左上方掠射：左上缘亮弧，右下缘一道较弱的背光
    float2 lightDir = normalize(float2(-0.42, -1.0));
    float facing = dot(grad, lightDir);
    float topArc = pow(max(facing, 0.0), 1.5);
    float backArc = pow(max(-facing, 0.0), 2.2) * 0.5;
    float rimLight = fresnel * (0.28 + topArc + backArc);

    // 底部焦散：光穿过曲面后在底边内侧汇聚成一道柔和的回光
    float bandX = (depth - 0.24) / 0.12;
    float band = exp(-bandX * bandX);
    float caustic = smoothstep(0.05, 0.95, np.y) * band * (1.0 - 0.55 * np.x * np.x);

    // 两道高光之间保留一道窄暗部，白色卡片上也能看到曲面轮廓。
    float bevel = smoothstep(0.0, 0.06, depth) * (1.0 - smoothstep(0.06, 0.24, depth));
    float shade = edgeShade * bevel * (0.55 + 0.45 * clamp(-facing, 0.0, 1.0));
    rgb *= 1.0 - shade;

    // 只混入反射光，避免底栏和滑块的两次叠加把浅色背景推成纯白。
    rgb = mix(rgb, rimColor.rgb * a, min(rimColor.a * rimLight, 1.0));
    rgb = mix(rgb, causticColor.rgb * a, causticColor.a * caustic);

    return half4(clamp(rgb, 0.0, a), a);
}
"""
