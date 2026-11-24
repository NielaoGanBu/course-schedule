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
 * 只在调试包里：把小组件的三种尺寸、各种状态并排画出来，方便看设计。
 * adb shell am start -n top.nyqking.kb.debug/top.nyqking.kb.WidgetGalleryActivity
 * 用 App 里已经存下的课表；时间在下面的 CASES 里写死。
 */
class WidgetGalleryActivity : Activity() {
    private val cases = listOf(
        "正在上课" to "2026-11-25T08:52",
        "课间（下一节）" to "2026-11-25T09:31",
        "今天上完了" to "2026-11-24T21:00",
        "学期结束" to "2027-03-01T09:00",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (48 * d).toInt(), (16 * d).toInt(), (48 * d).toInt())
            setBackgroundColor(Color.parseColor("#12151b"))
        }
        val schedule = ScheduleStore.load(this)
        val all = cases.map { (label, t) -> label to WidgetUpdater.Content.of(schedule, LocalDateTime.parse(t)) } +
            ("还没登录" to WidgetUpdater.Content.of(null, LocalDateTime.now()))
        val only = intent.getStringExtra("size") // 1、2、3：只看一种尺寸
        for ((label, c) in all) {
            col.addView(TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#9aa3b0"))
                setPadding(0, (14 * d).toInt(), 0, (6 * d).toInt())
            })
            val ruler = c.ruler?.let { Ruler.draw(this, it, 360f - 36f) }
            val variants = listOf(
                Triple("1", 100, WidgetUpdater.compact(this, c)),
                Triple("2", 224, WidgetUpdater.day(this, c, ruler, maxRows = 1, rowsTitle = false)),
                Triple("3", 340, WidgetUpdater.day(this, c, ruler, maxRows = 3, rowsTitle = true)),
            ).filter { only == null || it.first == only }
            for ((_, h, rv) in variants) {
                val box = FrameLayout(this)
                box.addView(rv.apply(this, box))
                col.addView(box, LinearLayout.LayoutParams((360 * d).toInt(), (h * d).toInt()).apply { bottomMargin = (10 * d).toInt() })
            }
        }
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
