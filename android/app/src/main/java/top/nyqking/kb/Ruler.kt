package top.nyqking.kb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.time.LocalTime

/**
 * 小组件底部的节次尺，和网页“现在”卡片底部那条同一个画法（web/app.js 的 renderRuler）：
 * 每节课一小段，这天有课的段是深灰，上完的变浅，正在上或下一节是蓝色，蓝色竖线是现在。
 * 小组件不能自己画，所以按小组件的实际宽度画成一张图放进 ImageView。
 */
object Ruler {
    data class Spec(
        val periods: List<Pair<Int, Schedule.Period>>,
        val slots: List<Schedule.Slot>, // 尺子画的那一天的课
        val focus: Schedule.Slot?,      // 蓝色那节
        val focusMust: Boolean,         // 蓝色那节加红框
        val now: LocalTime?,            // 尺子画的是今天时才有竖线
    )

    fun draw(ctx: Context, spec: Spec, widthDp: Float, inApp: Boolean = false): Bitmap? {
        if (spec.periods.isEmpty() || widthDp < 32) return null
        val d = ctx.resources.displayMetrics.density
        val sp = ctx.resources.displayMetrics.scaledDensity.coerceAtMost(d * 1.3f) // 字号跟系统设置，但别把尺子撑爆
        val w = (widthDp * d).toInt().coerceAtLeast(1)
        val trackH = 18 * d
        val labelSize = 10 * sp
        val h = (trackH + 4 * d + labelSize * 1.3f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val t0 = minutes(spec.periods.first().second.start)
        val t1 = minutes(spec.periods.last().second.end)
        if (t1 <= t0) return null
        fun x(m: Int) = (m - t0).toFloat() / (t1 - t0) * w

        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val segTop = 6 * d
        val segH = 6 * d
        val r = 2 * d
        val gap = 1.5f * d // 相邻两节之间留一条缝，看得出是一节一节的
        val nowMin = spec.now?.let { it.hour * 60 + it.minute }
        for ((n, p) in spec.periods) {
            val slot = spec.slots.firstOrNull { n in it.course.startSection..it.course.endSection }
            val done = nowMin != null && minutes(p.end) <= nowMin
            fill.color = when {
                slot == null -> ctx.getColor(if (inApp) R.color.app_divider else R.color.ruler_empty)
                slot == spec.focus -> ctx.getColor(if (inApp) R.color.app_accent else R.color.hue)
                done -> ctx.getColor(if (inApp) R.color.app_outline else R.color.ruler_done)
                else -> ctx.getColor(R.color.ruler_has)
            }
            val rect = RectF(x(minutes(p.start)) + gap / 2, segTop, x(minutes(p.end)) - gap / 2, segTop + segH)
            c.drawRoundRect(rect, r, r, fill)
            if (slot != null && slot == spec.focus && spec.focusMust) {
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.5f * d
                    color = ctx.getColor(if (inApp) R.color.app_error else R.color.negative)
                }
                val o = 1.25f * d
                c.drawRoundRect(RectF(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o), r + o, r + o, stroke)
            }
        }

        if (nowMin != null && nowMin in t0..t1) {
            fill.color = ctx.getColor(if (inApp) R.color.app_accent else R.color.hue)
            val nx = x(nowMin).coerceIn(d, w - d)
            c.drawRoundRect(RectF(nx - d, 0f, nx + d, trackH), d, d, fill)
        }

        // 只标上午、下午、晚上三段的起点（第 1、6、11 节）
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ctx.getColor(if (inApp) R.color.app_muted else R.color.muted)
            textSize = labelSize
            typeface = Typeface.DEFAULT
            fontFeatureSettings = "tnum"
        }
        val baseline = trackH + 4 * d + labelSize
        val marks = listOf(1, 6, 11).mapNotNull { n -> spec.periods.firstOrNull { it.first == n }?.second?.start }
        marks.forEachIndexed { i, s ->
            val label = "%02d:%02d".format(s.hour, s.minute)
            val tw = text.measureText(label)
            val lx = if (i == 0) 0f else (x(minutes(s)) - tw / 2).coerceIn(0f, (w - tw).coerceAtLeast(0f))
            c.drawText(label, lx, baseline, text)
        }
        return bmp
    }

    private fun minutes(t: LocalTime) = t.hour * 60 + t.minute
}
