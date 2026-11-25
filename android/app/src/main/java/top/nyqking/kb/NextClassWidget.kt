package top.nyqking.kb

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** 桌面小组件“下一节课” */
class NextClassWidget : AppWidgetProvider() {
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
        WidgetUpdater.updateAll(context) // 最后一个小组件移走了：取消定时刷新
    }
}

/** 开机、改时间、换时区、App 更新后，重画一遍并重新约下一次刷新 */
class WidgetRefresher : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WidgetUpdater.updateAll(context)
    }
}
