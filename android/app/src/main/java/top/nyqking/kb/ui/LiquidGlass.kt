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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize

/*
 * 液态玻璃：把底下的页面录成一层，在玻璃的位置重画一遍，再叠上模糊、提饱和和边缘折射。
 *
 * 做法参考 Kyant0/AndroidLiquidGlass（Backdrop 库，Apache-2.0，Copyright 2025 Kyant）：
 * 背景录层 + RenderEffect 的思路，以及下面的圆角矩形 SDF 折射着色器都改编自它。
 * 没有直接引入那个库：它要求 Kotlin 2.3+ 和更新的 Compose，会把整个项目的依赖一起抬高。
 *
 * 分级降级：
 * - Android 13+：模糊 + 提饱和 + 边缘折射（真正的“液态”效果）
 * - Android 12：只有模糊和提饱和（磨砂玻璃）
 * - Android 11 及以下：不录背景，调用方画原来的半透明渐变
 */

/** 能被玻璃“透过去看到”的那层内容（这里是三个页面） */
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
        (shader as? RuntimeShader) ?: RuntimeShader(REFRACTION_SHADER).also { shader = it }

    /** 参数和尺寸都没变时沿用上一次的 RenderEffect，避免每帧重建 */
    internal fun needsEffect(params: GlassParams, size: IntSize): Boolean {
        if (params == lastKey && size == lastSize) return false
        lastKey = params
        lastSize = size
        return true
    }
}

/**
 * @param blurPx 模糊半径
 * @param saturation 提饱和，1 为不变；玻璃后面的颜色更鲜亮是液态玻璃的关键观感
 * @param refractionHeightPx 从边缘往里多宽的一圈会发生折射
 * @param refractionAmountPx 折射把画面往里“拽”多少
 * @param dispersion 色散：边缘出现一点彩虹边，拖动时打开
 */
data class GlassParams(
    val blurPx: Float,
    val saturation: Float = 1f,
    val refractionHeightPx: Float = 0f,
    val refractionAmountPx: Float = 0f,
    val dispersion: Boolean = false,
)

/** 当前系统能不能画真正的玻璃（模糊至少需要 Android 12） */
val glassSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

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
                drawRect(background)
                this@drawWithContent.drawContent()
            }
            drawLayer(layer)
        }
}

/**
 * 在元素背后画出透过玻璃看到的 [backdrop]。调用方负责把它裁成胶囊（放在 clip 之后，或自己 clipPath）。
 * [params] 在绘制阶段读取，返回 null 时这一帧不画玻璃。
 */
fun Modifier.liquidGlass(
    backdrop: GlassBackdrop?,
    lens: GlassLens?,
    params: () -> GlassParams?,
): Modifier {
    if (backdrop == null || lens == null) return this
    return this
        .onGloballyPositioned { lens.coordinates = it }
        .drawBehind { drawGlass(backdrop, lens, params()) }
}

private fun DrawScope.drawGlass(backdrop: GlassBackdrop, lens: GlassLens, params: GlassParams?) {
    if (params == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val source = backdrop.coordinates ?: return
    val mine = lens.coordinates ?: return
    if (!source.isAttached || !mine.isAttached) return
    // 用中心点对齐：玻璃自己被放大（拖动时“鼓起来”）时，看到的画面以中心为准一起放大，像放大镜
    val center = Offset(size.width / 2f, size.height / 2f)
    val offset = try {
        source.localPositionOf(mine, center) - center
    } catch (_: Exception) {
        mine.positionInWindow() - source.positionInWindow()
    }
    val intSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
    val layer = lens.layer
    layer.record(intSize) {
        translate(-offset.x, -offset.y) { drawLayer(backdrop.layer) }
    }
    if (lens.needsEffect(params, intSize)) {
        layer.renderEffect = buildEffect(lens, params, size.width, size.height)?.asComposeRenderEffect()
    }
    drawLayer(layer)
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
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && p.refractionHeightPx > 0.5f && p.refractionAmountPx > 0.5f) {
        val refraction = refractionEffect(lens, p, w, h)
        effect = if (effect == null) refraction else android.graphics.RenderEffect.createChainEffect(refraction, effect)
    }
    return effect
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun refractionEffect(lens: GlassLens, p: GlassParams, w: Float, h: Float): android.graphics.RenderEffect {
    val r = minOf(w, h) / 2f
    val shader = lens.lensShader().apply {
        setFloatUniform("size", w, h)
        setFloatUniform("cornerRadius", r)
        setFloatUniform("refractionHeight", p.refractionHeightPx.coerceAtMost(r))
        setFloatUniform("refractionAmount", -p.refractionAmountPx)
        setFloatUniform("dispersion", if (p.dispersion) 1f else 0f)
    }
    return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
}

/*
 * 圆角矩形（胶囊）折射，改编自 Kyant0/AndroidLiquidGlass 的 RoundedRectRefraction 着色器。
 *
 *    Copyright 2025 Kyant
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 *    Unless required by applicable law or agreed to in writing, software distributed under the
 *    License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND.
 *
 * 改动：四角统一半径；色散简化成红、绿、蓝三次采样，开关用 uniform 控制，省掉一份着色器。
 */
private const val REFRACTION_SHADER = """
uniform shader content;
uniform float2 size;
uniform float cornerRadius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float dispersion;

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centered = coord - halfSize;
    float sd = sdRoundedRect(centered, halfSize, cornerRadius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);
    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(cornerRadius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centered, halfSize, gradRadius));
    float2 refracted = coord + d * grad;
    if (dispersion < 0.5) {
        return content.eval(refracted);
    }
    float strength = (centered.x * centered.y) / (halfSize.x * halfSize.y);
    float2 spread = d * grad * strength * 0.6;
    half4 mid = content.eval(refracted);
    half r = content.eval(refracted + spread).r;
    half b = content.eval(refracted - spread).b;
    return half4(r, mid.g, b, mid.a);
}
"""
