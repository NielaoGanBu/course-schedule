package top.nyqking.kb

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import top.nyqking.kb.ui.hasValidRoom
import top.nyqking.kb.ui.hm
import top.nyqking.kb.ui.relativeDayLabel
import top.nyqking.kb.ui.sectionsText
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 课前通知提醒引擎：
 * - 普通课程走高优先级横幅渠道（柔和双震）；
 * - 标记「不得翘课」的课程走专属强提醒渠道（红色高亮 + 急促三连震 + 醒目理由展开 + 可选提前 30 分钟二次防睡过头预提醒）。
 * 零常驻后台，复用 AlarmManager 每次只预约最近的一条，触发后再续约下一条。
 */
object ClassReminders {
    private const val PREFS = "class_reminders"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LEAD_MIN = "lead_minutes"
    private const val KEY_MUST_STRONG = "must_strong"
    private const val KEY_MUST_EARLY = "must_extra_early"
    private const val KEY_LAST_FIRED = "last_fired_key"

    const val CHANNEL_NORMAL = "class_reminder"
    const val CHANNEL_MUST = "must_attend_reminder"

    private const val ACTION_FIRE = "top.nyqking.kb.ACTION_CLASS_REMINDER"
    private const val REQ_ALARM = 1001

    private const val EXTRA_KEY = "r_key"
    private const val EXTRA_COURSE = "r_course"
    private const val EXTRA_ROOM = "r_room"
    private const val EXTRA_TIME = "r_time"
    private const val EXTRA_SECTIONS = "r_sections"
    private const val EXTRA_IS_MUST = "r_is_must"
    private const val EXTRA_MUST_REASON = "r_must_reason"
    private const val EXTRA_LEAD = "r_lead"
    private const val EXTRA_EARLY = "r_early"

    data class Settings(
        val enabled: Boolean = false,
        val leadMinutes: Int = 15,
        val mustStrongEnabled: Boolean = true,
        val mustExtraEarly: Boolean = true,
    )

    data class ScheduledEvent(
        val fireAt: LocalDateTime,
        val slot: Schedule.Slot,
        val leadMinutes: Int,
        val isMust: Boolean,
        val mustReason: String,
        val isEarlyWarning: Boolean,
    ) {
        val key: String get() = "${Schedule.occurrenceKey(slot.course, slot.week)}|${if (isEarlyWarning) "early" else "main"}|$leadMinutes"
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun readSettings(ctx: Context): Settings {
        val p = prefs(ctx)
        return Settings(
            enabled = p.getBoolean(KEY_ENABLED, false),
            leadMinutes = p.getInt(KEY_LEAD_MIN, 15).coerceIn(5, 60),
            mustStrongEnabled = p.getBoolean(KEY_MUST_STRONG, true),
            mustExtraEarly = p.getBoolean(KEY_MUST_EARLY, true),
        )
    }

    fun saveSettings(ctx: Context, settings: Settings) {
        prefs(ctx).edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putInt(KEY_LEAD_MIN, settings.leadMinutes)
            .putBoolean(KEY_MUST_STRONG, settings.mustStrongEnabled)
            .putBoolean(KEY_MUST_EARLY, settings.mustExtraEarly)
            .apply()
        ensureChannels(ctx)
        reschedule(ctx)
    }

    fun hasNotificationPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val normal = NotificationChannel(
            CHANNEL_NORMAL,
            "上课前提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "课前按时弹出教室、课名与节次"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 160, 100, 160)
            enableLights(true)
            lightColor = Color.parseColor("#2556D8")
        }

        val must = NotificationChannel(
            CHANNEL_MUST,
            "「不得翘课」专属强提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "标记为不得翘课的课程，使用更明显的红标提示与三连震动"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 280, 120, 280, 120, 440)
            enableLights(true)
            lightColor = Color.parseColor("#D92D3A")
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannel(normal)
        nm.createNotificationChannel(must)
    }

    /** 找出距离当前最近的一条待触发提醒 */
    fun findNextEvent(ctx: Context, now: LocalDateTime = LocalDateTime.now()): ScheduledEvent? {
        val settings = readSettings(ctx)
        if (!settings.enabled) return null
        val schedule = ScheduleStore.load(ctx) ?: return null
        return findNextEvent(schedule, settings, now)
    }

    internal fun findNextEvent(schedule: Schedule, settings: Settings, now: LocalDateTime): ScheduledEvent? {
        val today = now.toLocalDate()
        var best: ScheduledEvent? = null
        for (offset in 0L..14L) {
            val d = today.plusDays(offset)
            if (schedule.isAfterTerm(d)) break
            val slots = schedule.slotsOn(d)
            for (slot in slots) {
                val mustReason = schedule.mustReason(slot)
                val isMust = mustReason != null
                val candidates = mutableListOf<ScheduledEvent>()

                val mainFire = slot.startAt.minusMinutes(settings.leadMinutes.toLong())
                if (mainFire.isAfter(now)) {
                    candidates += ScheduledEvent(
                        fireAt = mainFire,
                        slot = slot,
                        leadMinutes = settings.leadMinutes,
                        isMust = isMust,
                        mustReason = mustReason.orEmpty(),
                        isEarlyWarning = false,
                    )
                }

                // 不得翘课专属防睡过头预提醒（当前置时间小于 25 分钟时，提前 30 分钟先拉响一次预提醒）
                if (isMust && settings.mustStrongEnabled && settings.mustExtraEarly && settings.leadMinutes < 25) {
                    val earlyFire = slot.startAt.minusMinutes(30L)
                    if (earlyFire.isAfter(now)) {
                        candidates += ScheduledEvent(
                            fireAt = earlyFire,
                            slot = slot,
                            leadMinutes = 30,
                            isMust = true,
                            mustReason = mustReason.orEmpty(),
                            isEarlyWarning = true,
                        )
                    }
                }

                for (ev in candidates) {
                    if (best == null || ev.fireAt.isBefore(best.fireAt)) best = ev
                }
            }
            if (best != null && offset >= 1L) break
        }
        return best
    }

    fun nextSummary(ctx: Context, now: LocalDateTime = LocalDateTime.now()): String? {
        val ev = findNextEvent(ctx, now) ?: return null
        val dayStr = relativeDayLabel(now.toLocalDate(), ev.fireAt.toLocalDate())
        val roomOrName = if (hasValidRoom(ev.slot.course.room)) ev.slot.course.room else ev.slot.course.name
        val tag = when {
            ev.isEarlyWarning -> " · 不得翘课 30 分预提醒"
            ev.isMust -> " · 不得翘课强提醒"
            else -> ""
        }
        return "下次提醒：$dayStr ${ev.fireAt.toLocalTime().hm()} · $roomOrName$tag"
    }

    fun reschedule(ctx: Context) {
        val settings = readSettings(ctx)
        if (!settings.enabled || !hasNotificationPermission(ctx)) {
            cancel(ctx)
            return
        }
        ensureChannels(ctx)
        val ev = findNextEvent(ctx)
        if (ev == null) {
            cancel(ctx)
            return
        }
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmPendingIntent(ctx, ev)
        val triggerMs = ev.fireAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
        } else {
            am.setWindow(AlarmManager.RTC_WAKEUP, triggerMs, 60_000L, pi)
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE)
        val pi = PendingIntent.getBroadcast(
            ctx,
            REQ_ALARM,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    /** 在提醒设置里一键测试普通通知或「不得翘课」强提示效果 */
    fun sendTestNotification(ctx: Context, isMust: Boolean) {
        if (!hasNotificationPermission(ctx)) return
        ensureChannels(ctx)
        val lead = readSettings(ctx).leadMinutes
        if (isMust) {
            postNotification(
                ctx = ctx,
                notifId = 2002,
                courseName = "毛泽东思想和中国特色社会主义理论体系概论",
                room = "综合楼D区101",
                timeRange = "18:00–20:10",
                sections = "第 11–13 节",
                isMust = true,
                mustReason = "每节雷达点名 · 考勤占20%",
                leadMinutes = lead,
                isEarlyWarning = false,
                useStrongMust = true,
            )
        } else {
            postNotification(
                ctx = ctx,
                notifId = 2001,
                courseName = "大学物理A(2)",
                room = "三教406",
                timeRange = "13:00–14:25",
                sections = "第 6–7 节",
                isMust = false,
                mustReason = "",
                leadMinutes = lead,
                isEarlyWarning = false,
                useStrongMust = false,
            )
        }
    }

    internal fun handleFired(ctx: Context, intent: Intent) {
        val settings = readSettings(ctx)
        if (settings.enabled && hasNotificationPermission(ctx)) {
            ensureChannels(ctx)
            val key = intent.getStringExtra(EXTRA_KEY).orEmpty()
            val lastKey = prefs(ctx).getString(KEY_LAST_FIRED, null)
            if (key.isNotEmpty() && key != lastKey) {
                prefs(ctx).edit().putString(KEY_LAST_FIRED, key).apply()
                val courseName = intent.getStringExtra(EXTRA_COURSE).orEmpty()
                val room = intent.getStringExtra(EXTRA_ROOM).orEmpty()
                val timeRange = intent.getStringExtra(EXTRA_TIME).orEmpty()
                val sections = intent.getStringExtra(EXTRA_SECTIONS).orEmpty()
                val isMust = intent.getBooleanExtra(EXTRA_IS_MUST, false)
                val reason = intent.getStringExtra(EXTRA_MUST_REASON).orEmpty()
                val lead = intent.getIntExtra(EXTRA_LEAD, settings.leadMinutes)
                val early = intent.getBooleanExtra(EXTRA_EARLY, false)

                if (courseName.isNotEmpty()) {
                    postNotification(
                        ctx = ctx,
                        notifId = (key.hashCode() and 0x7FFF) + 3000,
                        courseName = courseName,
                        room = room,
                        timeRange = timeRange,
                        sections = sections,
                        isMust = isMust,
                        mustReason = reason,
                        leadMinutes = lead,
                        isEarlyWarning = early,
                        useStrongMust = isMust && settings.mustStrongEnabled,
                    )
                }
            }
        }
        // 立刻预约下一节课的提醒
        reschedule(ctx)
    }

    private fun postNotification(
        ctx: Context,
        notifId: Int,
        courseName: String,
        room: String,
        timeRange: String,
        sections: String,
        isMust: Boolean,
        mustReason: String,
        leadMinutes: Int,
        isEarlyWarning: Boolean,
        useStrongMust: Boolean,
    ) {
        val validRoom = hasValidRoom(room)
        val placeLabel = if (validRoom) room else courseName

        val title = when {
            useStrongMust && isEarlyWarning -> "⚠ 不得翘课预提醒 · 30 分钟后 · $placeLabel"
            useStrongMust -> "⚠ 不得翘课 · ${leadMinutes} 分钟后上课 · $placeLabel"
            isMust -> "不得翘课 · ${leadMinutes} 分钟后 · $placeLabel"
            else -> "${leadMinutes} 分钟后上课 · $placeLabel"
        }

        val summary = buildString {
            if (validRoom) append("$courseName · ")
            append(timeRange)
            if (sections.isNotBlank()) append(" · $sections")
            if (!validRoom) append(" · ${room.ifBlank { "未排地点" }}")
        }

        val bigBody = buildString {
            append(summary)
            if (isMust) {
                append("\n")
                if (mustReason.isNotBlank()) {
                    append("不得翘课理由：$mustReason")
                } else {
                    append("已标记为「不得翘课」，请提前出发别迟到！")
                }
            }
        }

        val openIntent = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(WidgetUpdater.EXTRA_OPEN_WEEK, false)
        val openPi = PendingIntent.getActivity(
            ctx,
            notifId,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val channel = if (useStrongMust) CHANNEL_MUST else CHANNEL_NORMAL
        val builder = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notif_class)
            .setContentTitle(title)
            .setContentText(if (isMust && mustReason.isNotBlank()) "理由：$mustReason · $courseName" else summary)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(bigBody),
            )
            .setColor(if (useStrongMust) Color.parseColor("#D92D3A") else Color.parseColor("#2556D8"))
            .setColorized(useStrongMust)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(if (useStrongMust) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (useStrongMust) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)

        if (useStrongMust) {
            builder.setSubText("不得翘课强提醒")
        }

        runCatching {
            NotificationManagerCompat.from(ctx).notify(notifId, builder.build())
        }
    }

    private fun alarmPendingIntent(ctx: Context, ev: ScheduledEvent): PendingIntent {
        val c = ev.slot.course
        val intent = Intent(ctx, ReminderReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(EXTRA_KEY, ev.key)
            .putExtra(EXTRA_COURSE, c.name)
            .putExtra(EXTRA_ROOM, c.room)
            .putExtra(EXTRA_TIME, "${ev.slot.start.hm()}–${ev.slot.end.hm()}")
            .putExtra(EXTRA_SECTIONS, c.sectionsText())
            .putExtra(EXTRA_IS_MUST, ev.isMust)
            .putExtra(EXTRA_MUST_REASON, ev.mustReason)
            .putExtra(EXTRA_LEAD, ev.leadMinutes)
            .putExtra(EXTRA_EARLY, ev.isEarlyWarning)
        return PendingIntent.getBroadcast(
            ctx,
            REQ_ALARM,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ClassReminders.handleFired(context.applicationContext, intent)
    }
}
