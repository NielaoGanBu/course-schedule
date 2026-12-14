package top.nyqking.kb

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDateTime

/**
 * 调试包专用：预览全部 9 种桌面小组件。page=1/2 是原有 5 种，page=3 是倒计时、进度环、考试倒计时、待办与日程。
 * adb shell am start -n top.nyqking.kb.debug/top.nyqking.kb.WidgetGalleryActivity --es page 3
 */
class WidgetGalleryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (44 * d).toInt(), (16 * d).toInt(), (48 * d).toInt())
            setBackgroundColor(Color.parseColor("#E6EAF2"))
        }

        val schedule = ScheduleStore.load(this)
        val now = LocalDateTime.parse(intent.getStringExtra("now") ?: "2026-11-25T12:25")
        val zonedNow = now.atZone(SCHOOL_ZONE)
        val content = WidgetUpdater.Content.of(schedule, zonedNow)
        val ruler = content.ruler?.let { Ruler.draw(this, it, 360f - 36f) }

        fun addHeading(text: String) {
            col.addView(TextView(this).apply {
                this.text = text
                textSize = 12f
                setTextColor(Color.parseColor("#475569"))
                setPadding((4 * d).toInt(), (14 * d).toInt(), 0, (6 * d).toInt())
            })
        }

        fun addWidget(wDp: Int, hDp: Int, rv: android.widget.RemoteViews) {
            val box = FrameLayout(this)
            box.addView(rv.apply(this, box))
            col.addView(box, LinearLayout.LayoutParams((wDp * d).toInt(), (hDp * d).toInt()))
        }

        val only = intent.getStringExtra("page") ?: "1"
        if (only == "1") {
            addHeading("1. 下一节课 · 曜石微光 (4×2)")
            addWidget(360, 178, WidgetUpdater.obsidian(this, content, null))

            addHeading("2. 下一节课 · 极简方块 (2×2)  ×  并排对比")
            val pair = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val sq1 = FrameLayout(this).apply {
                val rv = WidgetUpdater.square(this@WidgetGalleryActivity, content)
                addView(rv.apply(this@WidgetGalleryActivity, this))
            }
            val mustContent = content.copy(must = "不得翘课 · 点名", state = "正在上课 · 20:10 下课", shortState = "正在上课")
            val sq2 = FrameLayout(this).apply {
                val rv = WidgetUpdater.square(this@WidgetGalleryActivity, mustContent)
                addView(rv.apply(this@WidgetGalleryActivity, this))
            }
            pair.addView(sq1, LinearLayout.LayoutParams((174 * d).toInt(), (174 * d).toInt()))
            pair.addView(sq2, LinearLayout.LayoutParams((174 * d).toInt(), (174 * d).toInt()).apply { marginStart = (12 * d).toInt() })
            col.addView(pair)

            addHeading("3. 下一节课 · 全能自适应 (4×2 + 精密刻度尺)")
            addWidget(360, 210, WidgetUpdater.day(this, content, ruler, maxRows = 1, rowsTitle = false))

            addHeading("4. 下一节课 · 紧凑条 (4×1)")
            addWidget(360, 88, WidgetUpdater.compact(this, content))
        } else if (only == "3") {
            addHeading("7. 倒计时 (4×1 / 2×1)")
            val cd = WidgetModels.countdown(schedule, now)
            addWidget(360, 72, WidgetUpdater.countdown(this, cd, wide = true))
            addWidget(170, 72, WidgetUpdater.countdown(this, cd, wide = false))

            addHeading("8. 今日进度环 (2×2)  ×  考试倒计时 (2×2)")
            val pair = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val ring = FrameLayout(this).apply {
                val rv = WidgetUpdater.ring(this@WidgetGalleryActivity, schedule, now, WidgetModels.dayProgress(schedule, now), null)
                addView(rv.apply(this@WidgetGalleryActivity, this))
            }
            val exam = FrameLayout(this).apply {
                val rv = WidgetUpdater.exam(this@WidgetGalleryActivity, WidgetModels.examCard(schedule, now), null)
                addView(rv.apply(this@WidgetGalleryActivity, this))
            }
            pair.addView(ring, LinearLayout.LayoutParams((174 * d).toInt(), (174 * d).toInt()))
            pair.addView(exam, LinearLayout.LayoutParams((174 * d).toInt(), (174 * d).toInt()).apply { marginStart = (12 * d).toInt() })
            col.addView(pair)

            addHeading("9. 待办与日程 (4×2)")
            addWidget(360, 190, WidgetUpdater.tasks(this, Agenda.load(this), now, null))
        } else {
            addHeading("5. 今日日程 · 完整时间轴 (4×3)")
            addWidget(360, 236, WidgetUpdater.agenda(this, schedule, zonedNow, null))

            addHeading("6. 本周课表 · 迷你周视图 (4×4)")
            addWidget(360, 356, WidgetUpdater.weekGrid(this, schedule, now, null))
        }

        setContentView(ScrollView(this).apply { addView(col) })
    }
}
