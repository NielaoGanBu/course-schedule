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
 * 调试包专用：预览全部 10 种桌面小组件。page=1/2 是原有 5 种，page=3 是倒计时、进度环、考试倒计时、待办与日程，
 * page=4 是今明课表双栏（浅色 / 深色各一张）。
 * adb shell am start -n top.nyqking.kb.debug/top.nyqking.kb.WidgetGalleryActivity --es page 4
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

        fun addWidget(wDp: Int, hDp: Int, rv: android.widget.RemoteViews, ctx: android.content.Context = this) {
            val box = FrameLayout(this)
            box.addView(rv.apply(ctx, box))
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
        } else if (only == "4") {
            // 强制浅色 / 深色的资源上下文，两种主题并排看
            fun themed(night: Boolean) = createConfigurationContext(
                android.content.res.Configuration(resources.configuration).apply {
                    uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO
                },
            )
            val light = themed(false)
            val dark = themed(true)
            fun row(name: String, time: String, room: String, must: Boolean = false, live: Boolean = false) =
                WidgetModels.TwoDayRow(name, time, room, WidgetModels.toneOf(name), must, live)
            val sample = WidgetModels.TwoDay(
                dayNumber = "15", weekTop = "14", weekBottom = "周", dowTop = "周", dowBottom = "二",
                tomorrowTitle = "明天 周三",
                today = WidgetModels.TwoDayColumn(
                    listOf(
                        row("线性代数", "13:00–14:40", "EJ103", live = true),
                        row("概率论与数理统计A", "15:00–16:40", "CJ303"),
                        row("金融法", "20:00–21:40", "DJ104", must = true),
                    ),
                    "",
                ),
                tomorrow = WidgetModels.TwoDayColumn(
                    listOf(row("Python与数据分析", "08:00–09:40", "CJ203"), row("公司金融", "10:00–11:40", "EJ204")),
                    "暂无其他课程",
                ),
            )
            addHeading("10. 今明课表 · 双栏 (4×2) · 示例数据 · 浅色")
            addWidget(360, 196, WidgetUpdater.twoDay(light, sample), light)
            addHeading("10. 今明课表 · 双栏 (4×2) · 示例数据 · 深色")
            addWidget(360, 196, WidgetUpdater.twoDay(dark, sample), dark)
            addHeading("10. 今明课表 · 双栏 (4×2) · 本机课表 ${now.toLocalDate()} ${now.toLocalTime()}")
            addWidget(360, 196, WidgetUpdater.twoDay(light, WidgetModels.twoDay(schedule, now)), light)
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
