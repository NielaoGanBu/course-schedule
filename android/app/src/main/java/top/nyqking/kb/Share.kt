package top.nyqking.kb

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import android.util.AtomicFile
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONArray
import org.json.JSONObject
import top.nyqking.kb.ui.clockRangeParts
import top.nyqking.kb.ui.hasValidRoom
import top.nyqking.kb.ui.hm
import top.nyqking.kb.ui.md
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Base64
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * 分享链接的编解码，格式和网页 web/s/codec.mjs 一致：
 *   https://kb.nyqking.top/s/#<base64url(deflate-raw(UTF-8 JSON))>
 * 课表数据只在 # 后面，打开链接时不会发给服务器。
 */
object ShareCodec {
    const val SITE = "https://kb.nyqking.top"

    data class Item(val date: LocalDate, val start: String, val end: String, val name: String, val room: String, val kind: String)

    sealed interface Shared {
        val name: String
        data class Occurrences(override val name: String, val title: String, val items: List<Item>) : Shared
        data class Courses(
            override val name: String,
            val monday: LocalDate,
            val periods: Map<Int, Schedule.Period>,
            val courses: List<Schedule.Course>,
            val actual: Boolean = false,
        ) : Shared
    }

    fun encode(json: JSONObject): String {
        val input = json.toString().toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    fun decode(payload: String): JSONObject {
        val bytes = Base64.getUrlDecoder().decode(payload.trim().trimStart('#').trimEnd('='))
        val inflater = Inflater(true)
        inflater.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        var guard = 0
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(buf, 0, n)
            require(++guard < 4096) { "数据太大" }
        }
        inflater.end()
        return JSONObject(out.toString(Charsets.UTF_8.name()))
    }

    fun link(json: JSONObject) = "$SITE/s/#${encode(json)}"

    /** 从 https://kb.nyqking.top/s/#… 或 usstkb://share#… 里取出数据部分 */
    fun payloadOf(uri: Uri?): String? {
        uri ?: return null
        val ok = (uri.scheme == "https" && uri.host == "kb.nyqking.top" && uri.path.orEmpty().startsWith("/s")) ||
            (uri.scheme == "usstkb" && uri.host == "share")
        return uri.encodedFragment?.takeIf { ok && it.isNotBlank() }
    }

    fun parse(json: JSONObject): Shared {
        require(json.optInt("v") == 1) { "看不懂这个分享，可能需要更新 App" }
        val name = json.optString("n")
        return when (json.optString("t")) {
            "o" -> {
                val arr = json.optJSONArray("items") ?: JSONArray()
                Shared.Occurrences(
                    name,
                    json.optString("title"),
                    (0 until arr.length()).mapNotNull { i ->
                        val a = arr.optJSONArray(i) ?: return@mapNotNull null
                        runCatching { Item(LocalDate.parse(a.getString(0)), a.optString(1), a.optString(2), a.optString(3), a.optString(4), a.optString(5, "c")) }.getOrNull()
                    },
                )
            }
            "c" -> {
                val p = json.getJSONArray("p")
                val periods = (0 until p.length()).associate { i ->
                    val a = p.getJSONArray(i)
                    a.getInt(0) to Schedule.Period(LocalTime.parse(a.getString(1)), LocalTime.parse(a.getString(2)))
                }
                val c = json.getJSONArray("c")
                val courses = (0 until c.length()).mapNotNull { i ->
                    val a = c.getJSONArray(i)
                    val mask = a.getLong(5)
                    val weeks = (1..32).filter { w -> (mask shr (w - 1)) and 1L == 1L }.toSet()
                    val day = a.getInt(2)
                    val s = a.getInt(3)
                    val e = a.getInt(4)
                    if (day !in 1..7 || s < 1 || e < s) null else Schedule.Course(a.getString(0), a.optString(1), "", day, s, e, weeks)
                }
                Shared.Courses(name, LocalDate.parse(json.getString("m")), periods, courses, json.optBoolean("actual"))
            }
            else -> error("看不懂这个分享，可能需要更新 App")
        }
    }

    /** 一段日期内的具体安排（课程、考试、自己的日程），已按校历处理放假和调休 */
    fun occurrences(
        schedule: Schedule,
        agenda: List<AgendaItem>,
        from: LocalDate,
        to: LocalDate,
        name: String,
        title: String,
        zone: ZoneId = SCHOOL_ZONE,
        agendaZone: ZoneId = zone,
    ): JSONObject {
        val since = from.atStartOfDay(zone).toInstant()
        val until = to.plusDays(1).atStartOfDay(zone).toInstant()
        fun startsInRange(start: Instant) = start >= since && start < until

        val rows = mutableListOf<Pair<Instant, List<String>>>()
        fun add(start: Instant, end: Instant?, name: String, room: String, kind: String) {
            val date = start.atZone(zone).toLocalDate()
            val (startText, endText) = clockRangeParts(start, end, zone)
            rows += start to listOf(date.toString(), startText, endText, name, room, kind)
        }

        schedule.slotsBetween(since, until).forEach { slot ->
            add(slot.startInstant, slot.endInstant, slot.course.name, slot.course.room, "c")
        }
        schedule.exams.forEach { exam ->
            exam.startInstant?.takeIf(::startsInRange)?.let {
                add(it, exam.endInstant.takeIf { exam.end != null }, exam.name, exam.room, "e")
            }
        }
        val firstAgendaDay = since.atZone(agendaZone).toLocalDate()
        val lastAgendaDay = until.minusNanos(1).atZone(agendaZone).toLocalDate()
        for (d in 0..java.time.temporal.ChronoUnit.DAYS.between(firstAgendaDay, lastAgendaDay)) {
            Agenda.eventsOn(agenda, firstAgendaDay.plusDays(d)).forEach { event ->
                val start = event.startAt.atZone(agendaZone).toInstant()
                if (!startsInRange(start)) return@forEach
                add(start, event.endAt.atZone(agendaZone).toInstant()
                    .takeIf { event.item.end != null }, event.item.title, event.item.place, "a")
            }
        }
        val items = JSONArray(rows.sortedBy { it.first }.map { JSONArray(it.second) })
        return JSONObject().put("v", 1).put("t", "o").put("n", name).put("title", title).put("items", items)
    }

    /** 整学期课表（给同学对比空闲），只带上课时间、课名、教室 */
    fun courses(schedule: Schedule, name: String): JSONObject {
        val monday = schedule.dateOf(1, 1) ?: error("还没读到开学日期，暂时不能分享整学期课表")
        val p = JSONArray()
        schedule.periodList().forEach { (n, per) -> p.put(JSONArray(listOf(n, per.start.hm(), per.end.hm()))) }
        val c = JSONArray()
        // 先按实际日期展开，再按相同时间地点合并，旧版网页也可按原格式读取。
        require(schedule.maxWeek <= 32) { "整学期分享最多支持 32 周" }
        CalendarExport.occurrences(schedule).groupBy { slot ->
            slot.course.copy(day = slot.date.dayOfWeek.value, weeks = emptySet())
        }.forEach { (base, slots) ->
            val course = base.copy(weeks = slots.mapNotNull { schedule.weekOf(it.date) }.toSet())
            val mask = course.weeks.filter { it in 1..32 }.fold(0L) { acc, w -> acc or (1L shl (w - 1)) }
            c.put(JSONArray(listOf(course.name, course.room, course.day, course.startSection, course.endSection, mask)))
        }
        return JSONObject().put("v", 1).put("t", "c").put("actual", true).put("n", name).put("m", monday.toString()).put("p", p).put("c", c)
    }

    /** 同学的整学期课表 → 可以按日期推算的 Schedule（放假调休沿用自己这边的校历） */
    fun toSchedule(c: Shared.Courses, calendar: SchoolCalendar): Schedule =
        Schedule(c.courses, c.periods, c.monday, emptyMap(), emptyMap(), calendar = if (c.actual) SchoolCalendar.EMPTY else calendar)

    // ---------- 发出去 ----------

    private fun exportFile(ctx: Context, name: String): File = File(File(ctx.cacheDir, "exports").apply { mkdirs() }, name)

    fun shareImageIntent(ctx: Context, bmp: Bitmap, title: String): Intent {
        val file = exportFile(ctx, "usst-kb-share.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "分享课表图片").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun shareTextIntent(text: String): Intent =
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "分享课表链接")

    fun qr(text: String, size: Int = 720): Bitmap {
        val matrix = QRCodeWriter().encode(
            text,
            BarcodeFormat.QR_CODE,
            size,
            size,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 2, EncodeHintType.CHARACTER_SET to "UTF-8"),
        )
        val pixels = IntArray(matrix.width * matrix.height) { i ->
            if (matrix.get(i % matrix.width, i / matrix.width)) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }
}

/** 把课表画成适合发到微信 / QQ 的图片（总是浅色，不跟随深色模式） */
object ShareImage {
    private const val W = 1080
    private val BG = Color.parseColor("#F3F5F9")
    private val INK = Color.parseColor("#0E121B")
    private val MUTED = Color.parseColor("#646E80")
    private val ACCENT = Color.parseColor("#2556D8")
    private val MUST = Color.parseColor("#D92D3A")
    private val LINE = Color.parseColor("#E2E6EE")

    private fun lightContext(ctx: Context): Context {
        val cfg = Configuration(ctx.resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        return ctx.createConfigurationContext(cfg)
    }

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun frame(title: String, subtitle: String, bodyHeight: Int, drawBody: (Canvas, Float) -> Unit): Bitmap {
        val headerH = 190
        val footerH = 96
        val bmp = Bitmap.createBitmap(W, headerH + bodyHeight + footerH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(BG)
        c.drawText(title, 64f, 108f, text(56f, INK, bold = true))
        c.drawText(subtitle, 64f, 158f, text(32f, MUTED))
        drawBody(c, headerH.toFloat())
        val foot = text(28f, MUTED)
        c.drawText("上理课表 · kb.nyqking.top", 64f, (headerH + bodyHeight + 58).toFloat(), foot)
        return bmp
    }

    fun week(ctx: Context, schedule: Schedule, week: Int, name: String): Bitmap {
        val light = lightContext(ctx)
        val grid = WeekWidgetRenderer.draw(light, schedule, week, LocalDateTime.of(1970, 1, 1, 0, 0), widthDp = 420f, heightDp = 620f)
            ?: error("课表太小，画不出来")
        val inner = W - 96
        val scaled = Bitmap.createScaledBitmap(grid, inner - 40, ((inner - 40).toFloat() / grid.width * grid.height).toInt(), true)
        val bodyH = scaled.height + 40
        val first = schedule.dateOf(week, 1)
        val last = schedule.dateOf(week, schedule.weekView(week).columns)
        val title = (if (name.isNotBlank()) "$name 的课表 · " else "") + "第 $week 周"
        val sub = if (first != null && last != null) "${first.md()} – ${last.md()} · ${schedule.weekView(week).items.count { !it.cancelled }} 节课" else ""
        return frame(title, sub, bodyH) { c, top ->
            val card = RectF(48f, top, (W - 48).toFloat(), top + bodyH)
            c.drawRoundRect(card, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            c.drawBitmap(scaled, 68f, top + 20f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    fun day(schedule: Schedule, agenda: List<AgendaItem>, date: LocalDate, name: String, zone: ZoneId): Bitmap {
        val json = ShareCodec.occurrences(schedule, agenda, date, date, name, "", zone)
        val items = (ShareCodec.parse(json) as ShareCodec.Shared.Occurrences).items
        val rowH = 150
        val bodyH = if (items.isEmpty()) 200 else items.size * rowH + 24
        val schoolDay = date.atStartOfDay(zone).offset == SCHOOL_ZONE
        val info = schedule.dayInfo(date).takeIf { schoolDay }
        val week = schedule.weekOf(date).takeIf { schoolDay }
        val title = (if (name.isNotBlank()) "$name · " else "") + "${date.md()} ${Schedule.DAY_NAMES[date.dayOfWeek.value]}"
        val sub = listOfNotNull(
            week?.takeIf { it >= 1 }?.let { "第 $it 周" },
            when {
                info?.off == true -> "${info.name.ifBlank { "放假" }} · 停课"
                info?.asDate != null -> "调休，上 ${info.asDate.md()} 的课"
                else -> null
            },
            "${items.count { it.kind == "c" }} 节课",
            if (schoolDay) null else zone.id,
        ).joinToString(" · ")
        return frame(title, sub, bodyH) { c, top ->
            val card = RectF(48f, top, (W - 48).toFloat(), top + bodyH)
            c.drawRoundRect(card, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            if (items.isEmpty()) {
                c.drawText("这天没有课，好好休息。", 96f, top + 116f, text(36f, MUTED))
                return@frame
            }
            val timeP = text(34f, ACCENT, bold = true)
            val nameP = text(38f, INK, bold = true)
            val roomP = text(30f, MUTED)
            fun startLabel(item: ShareCodec.Item) =
                if (item.date == date) item.start else "${item.date.md()} ${item.start}"
            val timeWidth = items.maxOf { maxOf(timeP.measureText(startLabel(it)), roomP.measureText(it.end)) }
            val nameX = maxOf(300f, 96f + timeWidth + 32f)
            val maxW = W - 96f - nameX
            val line = Paint().apply { color = LINE; strokeWidth = 2f }
            items.forEachIndexed { i, it ->
                val y = top + 12 + i * rowH
                if (i > 0) c.drawLine(96f, y.toFloat(), (W - 96).toFloat(), y.toFloat(), line)
                timeP.color = if (it.kind == "e") MUST else ACCENT
                c.drawText(startLabel(it), 96f, y + 66f, timeP)
                if (it.end.isNotBlank()) c.drawText(it.end, 96f, y + 112f, roomP)
                val label = when (it.kind) { "e" -> "考试 · "; "a" -> "日程 · "; else -> "" }
                c.drawText(TextUtils.ellipsize(label + it.name, nameP, maxW, TextUtils.TruncateAt.END).toString(), nameX, y + 66f, nameP)
                val room = if (hasValidRoom(it.room)) it.room else "地点待定"
                c.drawText(TextUtils.ellipsize(room, roomP, maxW, TextUtils.TruncateAt.END).toString(), nameX, y + 112f, roomP)
            }
        }
    }

    private fun themedContext(ctx: Context, dark: Boolean): Context {
        val cfg = Configuration(ctx.resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        return ctx.createConfigurationContext(cfg)
    }

    /**
     * 一键生成 9:20（1080×2400）手机锁屏壁纸：
     * 顶部预留约 24% 呼吸空间避开锁屏大时钟，下方居中排布整周课表玻璃卡片。
     */
    fun wallpaper(ctx: Context, schedule: Schedule, week: Int, dark: Boolean, nickname: String = ""): Bitmap {
        val w = 1080
        val h = 2400
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        // 1. 细腻背景渐变与环境微光
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bgPaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            if (dark) intArrayOf(Color.parseColor("#111726"), Color.parseColor("#0A0D16"), Color.parseColor("#07090F"))
            else intArrayOf(Color.parseColor("#EEF3FC"), Color.parseColor("#F5F7FB"), Color.parseColor("#E9EEF7")),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        glowPaint.shader = RadialGradient(
            w * 0.5f, h * 0.34f, w * 0.72f,
            if (dark) Color.parseColor("#303B78FF") else Color.parseColor("#1C2556D8"),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glowPaint)

        // 2. 顶部留白下方的小标题条（避开锁屏大时钟）
        val cardTop = 640f
        val first = schedule.dateOf(week, 1)
        val view = schedule.weekView(week)
        val last = schedule.dateOf(week, view.columns)
        val title = (if (nickname.isNotBlank()) "$nickname · " else "") + "第 $week 周"
        val sub = buildString {
            if (first != null && last != null) append("${first.md()} – ${last.md()}  ·  ")
            append("${view.items.count { !it.cancelled }} 节课")
        }
        val titleColor = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0E121B")
        val mutedColor = if (dark) Color.parseColor("#8B97AD") else Color.parseColor("#5B6578")
        c.drawText(title, 68f, cardTop - 72f, text(48f, titleColor, bold = true))
        c.drawText(sub, 68f, cardTop - 24f, text(28f, mutedColor))

        // 3. 中部整周课表卡片
        val themed = themedContext(ctx, dark)
        val grid = WeekWidgetRenderer.draw(themed, schedule, week, LocalDateTime.of(1970, 1, 1, 0, 0), widthDp = 420f, heightDp = 610f)
            ?: error("课表暂时无法渲染")
        val cardMargin = 48f
        val innerW = (w - cardMargin * 2 - 40f).toInt()
        val innerH = (innerW.toFloat() / grid.width * grid.height).toInt().coerceAtMost(1480)
        val scaled = Bitmap.createScaledBitmap(grid, innerW, innerH, true)
        val cardRect = RectF(cardMargin, cardTop, w - cardMargin, cardTop + innerH + 44f)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#E6131926") else Color.parseColor("#F5FFFFFF")
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = if (dark) Color.parseColor("#26FFFFFF") else Color.parseColor("#D9E1EE")
        }
        c.drawRoundRect(cardRect, 40f, 40f, cardPaint)
        c.drawRoundRect(cardRect, 40f, 40f, strokePaint)
        c.drawBitmap(scaled, cardMargin + 20f, cardTop + 22f, Paint(Paint.FILTER_BITMAP_FLAG))

        // 4. 底部极简水印
        val foot = text(24f, mutedColor)
        val wm = "上理课表 · USST"
        c.drawText(wm, (w - foot.measureText(wm)) / 2f, h - 110f, foot)
        return bmp
    }

    /** 直接保存到系统相册（Pictures/上理课表），Android 10+ 无需申请存储权限 */
    fun saveToGallery(ctx: Context, bmp: Bitmap, displayName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$displayName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/上理课表")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) error("compress failed")
            } ?: error("openOutputStream failed")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        }.getOrElse {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }
}

/** 导入的同学课表（用来对比空闲），只存在本机 friends.json */
object Friends {
    data class Friend(val id: String, val name: String, val payload: String)

    private fun file(ctx: Context) = AtomicFile(File(ctx.filesDir, "friends.json"))

    @Synchronized
    fun load(ctx: Context): List<Friend> = runCatching {
        val arr = JSONArray(file(ctx).readFully().toString(Charsets.UTF_8))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Friend(o.getString("id"), o.getString("name"), o.getString("payload"))
        }
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(ctx: Context, list: List<Friend>) {
        val f = file(ctx)
        val out = f.startWrite()
        try {
            val arr = JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name).put("payload", it.payload) })
            out.write(arr.toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }

    /** 同名的覆盖（同学更新课表后重新发链接） */
    @Synchronized
    fun add(ctx: Context, name: String, payload: String): Friend {
        val list = load(ctx)
        val display = name.ifBlank { "同学 ${list.size + 1}" }
        val friend = Friend(list.firstOrNull { it.name == display }?.id ?: UUID.randomUUID().toString(), display, payload)
        save(ctx, list.filterNot { it.id == friend.id } + friend)
        return friend
    }

    @Synchronized
    fun remove(ctx: Context, id: String) = save(ctx, load(ctx).filterNot { it.id == id })

    @Synchronized
    fun clear(ctx: Context) {
        file(ctx).delete()
    }

    fun schedule(friend: Friend, calendar: SchoolCalendar): Schedule? = runCatching {
        ShareCodec.toSchedule(ShareCodec.parse(ShareCodec.decode(friend.payload)) as ShareCodec.Shared.Courses, calendar)
    }.getOrNull()
}

/** 对比空闲：某天每一节，大家是否都没课 */
object FreeTime {
    data class Block(val date: LocalDate, val firstSection: Int, val lastSection: Int, val start: LocalTime, val end: LocalTime)

    /** 每一节有几个人在上课（下标与 periodList 对齐） */
    fun busyCount(people: List<Schedule>, periods: List<Pair<Int, Schedule.Period>>, date: LocalDate): List<Int> =
        periods.map { (_, p) ->
            people.count { s -> s.slotsOn(date).any { it.start < p.end && it.end > p.start } }
        }

    /** 连续都没课的节次合成一段；午休、晚饭这种大于 30 分钟的空档会断开 */
    fun commonFree(people: List<Schedule>, periods: List<Pair<Int, Schedule.Period>>, date: LocalDate): List<Block> {
        val busy = busyCount(people, periods, date)
        val out = mutableListOf<Block>()
        var i = 0
        while (i < periods.size) {
            if (busy[i] != 0) { i++; continue }
            var j = i
            while (j + 1 < periods.size && busy[j + 1] == 0 &&
                java.time.Duration.between(periods[j].second.end, periods[j + 1].second.start).toMinutes() < 30
            ) j++
            out += Block(date, periods[i].first, periods[j].first, periods[i].second.start, periods[j].second.end)
            i = j + 1
        }
        return out
    }
}
