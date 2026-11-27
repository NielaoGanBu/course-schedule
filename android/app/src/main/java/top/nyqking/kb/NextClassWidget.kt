package top.nyqking.kb

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** 所有上理课表桌面小组件共用的基类，共享同一套精准定时刷新机制。 */
abstract class KbWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WidgetUpdater.ACTION_TICK) {
            WidgetHealth.tickArrived(context)
            WidgetUpdater.updateAll(context)
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        WidgetUpdater.updateAll(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, options: Bundle) {
        WidgetUpdater.updateAll(context)
    }

    override fun onDisabled(context: Context) {
        WidgetUpdater.updateAll(context)
    }
}

/** 1. 下一节课（全能自适应 4×1 / 4×2 / 4×3，沿用旧类名保障覆盖升级无缝保留） */
class NextClassWidget : KbWidgetProvider()

/** 2. 下一节课 · 极简方块 (2×2) */
class SquareNextWidget : KbWidgetProvider()

/** 3. 下一节课 · 曜石微光 (4×2 永暗玻璃流光风格) */
class ObsidianNextWidget : KbWidgetProvider()

/** 4. 今日日程 · 时间轴 (完整今日课表，上完自动预告明天) */
class TodayAgendaWidget : KbWidgetProvider()

/** 5. 本周课表 · 迷你周视图 (桌面一屏直览整周网格) */
class WeekGridWidget : KbWidgetProvider()

/** 开机、改时间、换时区、App 更新后，统一重画全部小组件并重排闹钟与上课提醒 */
class WidgetRefresher : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetUpdater.updateAll(context)
        ClassReminders.reschedule(context)
        ClassSession.sync(context)
    }
}
