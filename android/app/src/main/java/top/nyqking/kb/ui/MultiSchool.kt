package top.nyqking.kb.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import androidx.core.content.FileProvider
import top.nyqking.kb.school.DiagReport
import top.nyqking.kb.school.Diagnosis
import top.nyqking.kb.school.EmptyTermSchedule
import top.nyqking.kb.school.TermOptions
import top.nyqking.kb.school.TermOption
import top.nyqking.kb.school.TermOverride
import top.nyqking.kb.school.Terms
import top.nyqking.kb.school.ZhengfangParser
import top.nyqking.kb.school.DiagEvent
import top.nyqking.kb.school.DiagRedact
import top.nyqking.kb.school.Diagnostics
import top.nyqking.kb.school.EduSystem
import top.nyqking.kb.school.LocalImport
import top.nyqking.kb.school.NotLoggedInException
import top.nyqking.kb.school.ParseException
import top.nyqking.kb.school.ParseResult
import top.nyqking.kb.school.School
import top.nyqking.kb.school.SchoolImporter
import top.nyqking.kb.school.SchoolPrefs
import top.nyqking.kb.school.Schools
import top.nyqking.kb.school.SupportLevel
import top.nyqking.kb.school.WebSession
import top.nyqking.kb.school.TermStart
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 多校测试版的登录入口：选学校 →
 * 上理走原来的服务器通道（LoginScreen），其他学校在 App 里打开学校官方页面登录，再读取课表、确认后保存。
 */
@Composable
fun MultiSchoolEntry(
    savedUsername: String?,
    savedScheduleId: String?,
    isRefreshing: Boolean,
    lastSavedAt: Instant?,
    loading: Boolean,
    errorMessage: String?,
    onServerSubmit: (username: String, password: String, rememberPassword: Boolean) -> Unit,
    onImport: (username: String, data: JSONObject) -> Unit,
    onCancelRefresh: (() -> Unit)?,
    onCheckUpdate: () -> Unit,
    onLoadDemo: (() -> Unit)?,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    // 已经有课表时，默认就是那所学校（重新同步不用再选）
    var school by remember {
        mutableStateOf(
            savedUsername?.let { u -> SchoolPrefs.schoolOfUsername(u)?.let { s -> if (s.custom) SchoolPrefs.selected(app) else s } }
                ?: SchoolPrefs.selected(app)
                ?: savedUsername?.takeIf { it.isNotBlank() && !it.startsWith("@") }?.let { Schools.byId(Schools.USST) },
        )
    }
    var local by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var showDiag by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<ParseResult?>(null) }

    val current = school
    Box(Modifier.fillMaxSize()) {
        when {
            current == null || picking -> SchoolPickerScreen(
                selected = current,
                onPick = { s, address ->
                    SchoolPrefs.select(app, s, address)
                    Diagnostics.info(app, "选择学校", s.name, mapOf("系统" to s.system.label, "支持程度" to s.level.badge))
                    local = false
                    school = s
                    picking = false
                    pending = null
                },
                onBack = if (current != null) ({ picking = false }) else onCancelRefresh,
                onOpenDiagnostics = { showDiag = true },
            )
            current.system == EduSystem.USST_SERVER -> LoginScreen(
                initialUsername = savedUsername?.takeIf { !it.startsWith("@") }.orEmpty(),
                isRefreshing = isRefreshing,
                lastSavedAt = lastSavedAt,
                loading = loading,
                errorMessage = errorMessage,
                onSubmit = onServerSubmit,
                onForgetPassword = { top.nyqking.kb.LoginCredentials.forget(app) },
                onCancelRefresh = onCancelRefresh,
                onCheckUpdate = onCheckUpdate,
                onLoadDemo = onLoadDemo,
                brandTitle = "课表 多校测试版",
                extraMenu = listOf("切换学校" to { picking = true }, "诊断与反馈" to { showDiag = true }),
                belowCard = {
                    SchoolChip(current, onSwitch = { picking = true })
                },
            )
            current.system == EduSystem.LOCAL || local -> LocalImportScreen(
                school = current,
                onParsed = { pending = it },
                onBack = {
                    if (local) local = false
                    else if (onCancelRefresh != null) onCancelRefresh()
                    else picking = true
                },
                onShowToast = onShowToast,
            )
            else -> androidx.compose.runtime.key(current, attempt) {
                WebImportScreen(
                    school = current,
                    onReset = { attempt++ },
                    onParsed = { pending = it },
                    onBack = onCancelRefresh ?: { picking = true },
                    onSwitchSchool = { picking = true },
                    onLocal = { local = true },
                    onOpenDiagnostics = { showDiag = true },
                    onShowToast = onShowToast,
                )
            }
        }
        if (pending != null && current != null && !picking) ImportConfirmScreen(
            school = current,
            result = pending!!,
            refreshing = isRefreshing,
            saving = loading,
            errorMessage = errorMessage,
            onSave = { data ->
                if (savedUsername == SchoolPrefs.usernameFor(current) && savedScheduleId != null) {
                    data.put("scheduleId", savedScheduleId)
                }
                onImport(SchoolPrefs.usernameFor(current), data)
            },
            onBack = { pending = null },
            onOpenDiagnostics = { showDiag = true },
        )
        if (showDiag) {
            DiagnosticsScreen(school = current, onBack = { showDiag = false }, onShowToast = onShowToast)
        }
    }
}

// ---------------------------------------------------------------- 通用小件

@Composable
private fun TopBar(title: String, badge: String?, onBack: (() -> Unit)?, menu: List<Pair<String, () -> Unit>>) {
    val colors = LocalKbColors.current
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier.size(38.dp).clip(CircleShape).background(colors.surface)
                    .border(1.dp, colors.border, CircleShape).bouncyClick(pressedScale = 0.88f, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { IconChevron(left = true, color = colors.text, size = 15.dp) }
            Spacer(Modifier.width(10.dp))
        } else {
            KbLogoMark(size = 24.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (badge != null) {
            Spacer(Modifier.width(8.dp))
            Badge(badge)
        }
        Spacer(Modifier.weight(1f))
        if (menu.isNotEmpty()) {
            Box {
                Box(
                    modifier = Modifier.size(38.dp).clip(CircleShape).background(colors.surface)
                        .border(1.dp, colors.border, CircleShape).bouncyClick(pressedScale = 0.88f) { expanded = true },
                    contentAlignment = Alignment.Center,
                ) { IconMoreDots(color = colors.muted) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = colors.surface) {
                    menu.forEach { (label, action) ->
                        DropdownMenuItem(
                            text = { Text(label, color = colors.text, fontSize = 14.sp) },
                            onClick = { expanded = false; action() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, warn: Boolean = text != SupportLevel.STABLE.badge) {
    val colors = LocalKbColors.current
    Text(
        text,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (warn) colors.mustInk else colors.accent,
        modifier = Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (warn) colors.mustSoft else colors.accentSoft)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = LocalKbColors.current
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp)).padding(14.dp),
    ) { content() }
}

@Composable
private fun SchoolChip(school: School, onSwitch: () -> Unit) {
    val colors = LocalKbColors.current
    Row(
        modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).clip(RoundedCornerShape(16.dp))
            .background(colors.surface).border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .bouncyClick(pressedScale = 0.97f, onClick = onSwitch).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("当前学校：${school.name}", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
            Text("测试版 · 点这里切换学校", fontSize = 12.sp, color = colors.muted)
        }
        IconChevron(left = false, color = colors.muted, size = 14.dp)
    }
}

// ---------------------------------------------------------------- 选学校

@Composable
private fun SchoolPickerScreen(
    selected: School?,
    onPick: (School, String?) -> Unit,
    onBack: (() -> Unit)?,
    onOpenDiagnostics: () -> Unit,
) {
    val colors = LocalKbColors.current
    val context = LocalContext.current
    var customFor by remember { mutableStateOf<School?>(null) }
    var address by rememberSaveable { mutableStateOf(SchoolPrefs.customAddress(context.applicationContext).orEmpty()) }
    var addressError by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        TopBar("选择你的学校", "测试版", onBack, listOf("诊断与反馈" to onOpenDiagnostics))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text(
                "这是多校测试版，和上理课表正式版是两个独立的 App。已有 CSV、课表 HTML 或新 URP JSON 可选「本地课表」。其他学校的网页登录只在学校页面输入密码。",
                fontSize = 12.5.sp, lineHeight = 18.sp, color = colors.muted,
            )
            Spacer(Modifier.height(12.dp))
            val (preset, custom) = Schools.all.partition { !it.custom }
            preset.forEach { s ->
                SchoolRow(s, s.id == selected?.id) { onPick(s, null) }
                Spacer(Modifier.height(8.dp))
            }
            Text(
                "不在列表里？按你们学校教务系统的类型试试：",
                fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.muted,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp, start = 2.dp),
            )
            custom.forEach { s ->
                SchoolRow(s, s.id == selected?.id) { customFor = s; addressError = null }
                if (customFor?.id == s.id) {
                    Spacer(Modifier.height(6.dp))
                    Card {
                        Text("教务系统地址", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it; addressError = null },
                            singleLine = true,
                            placeholder = { Text("例如 jwxt.xxx.edu.cn/jwglxt", color = colors.muted.copy(alpha = 0.65f)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = colors.accent, unfocusedBorderColor = colors.border,
                                focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(s.note, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted)
                        addressError?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it, fontSize = 12.5.sp, color = colors.mustInk)
                        }
                        Spacer(Modifier.height(10.dp))
                        SheetButton("用这个地址", primary = true) {
                            val built = Schools.custom(s, address)
                            if (built == null) {
                                addressError = "地址看起来不对，请填教务系统首页的网址"
                            } else {
                                onPick(built, address.trim())
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SchoolRow(school: School, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalKbColors.current
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) colors.accent else colors.border, RoundedCornerShape(18.dp))
            .bouncyClick(pressedScale = 0.97f, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(school.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Spacer(Modifier.width(8.dp))
                Badge(school.level.badge)
            }
            Spacer(Modifier.height(3.dp))
            Text(school.system.label, fontSize = 12.sp, color = colors.muted)
            if (!school.custom && school.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(school.note, fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted)
            }
        }
        Spacer(Modifier.width(8.dp))
        IconChevron(left = false, color = colors.muted, size = 14.dp)
    }
}

// ---------------------------------------------------------------- 网页登录 + 读取

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

// 文件和粘贴的原文只存在本次导入中。选择 HTML 不会打开 WebView。
@Composable
private fun LocalImportScreen(
    school: School,
    onParsed: (ParseResult) -> Unit,
    onBack: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalKbColors.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val template = remember { context.assets.open("template.csv").bufferedReader().use { it.readText().removePrefix("\uFEFF") } }
    fun preview(read: () -> String) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    Diagnostics.attempt(context, school, "本地导入") { LocalImport.parse(school, read()) }
                }
                onParsed(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ParseException) {
                error = e.message
            } catch (_: Exception) {
                error = "读取失败，请检查文件格式和访问权限。"
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) preview {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { LocalImport.readUtf8(it) }
        }
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        TopBar("本地导入", school.shortName, onBack, emptyList())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("选择 UTF-8 编码的 CSV、课表 HTML 或新 URP JSON，最大 2 MB。文件只在本机解析，预览确认后才保存。", color = colors.muted, fontSize = 13.sp)
            SheetButton(if (busy) "正在读取…" else "选择 CSV、HTML 或新 URP JSON 文件", primary = true) {
                if (!busy) picker.launch(arrayOf("text/*", "application/json", "application/csv", "application/vnd.ms-excel", "application/octet-stream", "application/xhtml+xml"))
            }
            error?.let { Text(it, color = colors.mustInk, fontSize = 13.sp) }
            Card {
                Text("粘贴 CSV 或新 URP JSON", fontWeight = FontWeight.SemiBold, color = colors.text)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = input, onValueChange = { input = it; error = null }, minLines = 4, maxLines = 8,
                    enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("CSV 第一行请保留表头", color = colors.muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.text, unfocusedTextColor = colors.text,
                        focusedBorderColor = colors.accent, unfocusedBorderColor = colors.border,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                SheetButton("预览粘贴的课表", primary = false) {
                    val text = input
                    preview { text }
                }
            }
            Card {
                Text("CSV 示例", fontWeight = FontWeight.SemiBold, color = colors.text)
                Spacer(Modifier.height(6.dp))
                Text(template.trim(), fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
                Spacer(Modifier.height(10.dp))
                SheetButton("复制 CSV 模板", primary = false) {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("CSV 模板", template))
                    onShowToast("已复制 CSV 模板")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebImportScreen(
    school: School,
    onReset: () -> Unit,
    onParsed: (ParseResult) -> Unit,
    onBack: () -> Unit,
    onSwitchSchool: () -> Unit,
    onLocal: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalKbColors.current
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val session = remember { WebSession() }
    var manual by remember { mutableStateOf(false) }
    var empty by remember { mutableStateOf<EmptyTermSchedule?>(null) }
    val choices = remember(empty) {
        (empty?.options ?: TermOptions()).choices(school, empty?.requested?.yearCode?.toIntOrNull() ?: Terms.byDate().year)
    }
    var target by remember {
        val now = Terms.byDate()
        val code = when (school.system) {
            EduSystem.ZHENGFANG -> ZhengfangParser.rawCode(school, now)
            EduSystem.QIANGZHI -> "${now.year}-${now.year + 1}-${now.index}"
            else -> ""
        }
        mutableStateOf(TermOverride(if (school.system == EduSystem.ZHENGFANG) now.year.toString() else "", code))
    }
    var progress by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var desktop by rememberSaveable { mutableStateOf(false) }
    var created by remember { mutableStateOf<WebView?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var defaultUa by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = webView?.canGoBack() == true) { webView?.goBack() }

    DisposableEffect(school.id) {
        Diagnostics.info(app, "打开登录页", school.name, mapOf("地址" to DiagRedact.site(school.entryUrl), "WebView" to Diagnostics.webViewVersion()))
        onDispose {
            session.close {
                created?.apply {
                    stopLoading()
                    clearHistory()
                    clearFormData()
                    clearCache(true)
                    destroy()
                }
                SchoolPrefs.clearWebSession()
            }
        }
    }

    fun handleFailure(e: Throwable) {
        if (e is EmptyTermSchedule) {
            empty = e
            target = e.retryTarget
            manual = true
            message = e.message + if (e.recommended != null) " 已预选相邻学期。" else ""
            return
        }
        message = when (e) {
            is NotLoggedInException -> e.message
            is ParseException -> when (school.system) {
                EduSystem.TIMETABLEPLUS -> e.message
                EduSystem.URP -> e.message + "\n请在教务切换学期，打开课表 JSON 后读取当前页面。"
                else -> e.message + "\n可在教务里切换学期，打开「我的课表」后读取当前页面。"
            }
            else -> Diagnosis.classify(e).advice
        }
    }

    fun finish(result: ParseResult) {
        if (result.courseCount > 0) onParsed(result)
        else message = Diagnosis.EMPTY_TERM_SCHEDULE.advice
    }

    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding()) {
        TopBar(
            school.shortName, school.level.badge, onBack,
            listOf(
                "诊断与反馈" to onOpenDiagnostics,
                "导入 CSV、HTML 或新 URP JSON" to onLocal,
                "重新打开登录页" to { message = null; webView?.loadUrl(school.entryUrl); Unit },
                (if (desktop) "改回手机版页面" else "改用电脑版页面") to {
                    desktop = !desktop
                    webView?.let { w ->
                        w.settings.userAgentString = if (desktop) DESKTOP_UA else defaultUa
                        Diagnostics.info(app, "页面模式", if (desktop) "电脑版页面" else "手机版页面")
                        w.reload()
                    }
                    Unit
                },
                "清除登录状态" to {
                    onReset()
                    Diagnostics.info(app, "清除登录状态", "已清除网页登录信息")
                    onShowToast("已清除登录状态")
                },
                "切换学校" to onSwitchSchool,
            ),
        )
        Text(
            if (school.system == EduSystem.TIMETABLEPLUS) {
                "在下面西浦的官方页面登录（密码和动态口令只在学校页面里输入，App 不读取、不保存）。打开课表页、看到课表后，点「读取课表」。"
            } else {
                "在下面学校的官方页面登录（密码只在学校页面里输入，App 不读取、不保存）。看到教务系统首页后，点「读取课表」。"
            },
            fontSize = 12.sp, lineHeight = 17.sp, color = colors.muted,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (school.note.isNotBlank() && school.level != SupportLevel.STABLE) {
            Text(
                school.note, fontSize = 12.sp, lineHeight = 17.sp, color = colors.mustInk,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f }, color = colors.accent, trackColor = Color.Transparent,
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
        } else {
            Spacer(Modifier.height(2.dp))
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.setSupportMultipleWindows(false)
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    defaultUa = settings.userAgentString
                    if (desktop) settings.userAgentString = DESKTOP_UA
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        private var started = System.nanoTime()
                        private fun elapsed() = ((System.nanoTime() - started) / 1_000_000).toString()

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val scheme = request?.url?.scheme?.lowercase()
                            if (scheme == "http" || scheme == "https") return false
                            Diagnostics.warn(app, "页面跳转", "拦截了非网页跳转")
                            return true
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            started = System.nanoTime()
                            if (empty == null) message = null
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            Diagnostics.ok(
                                app, "页面加载", "已打开",
                                mapOf("地址" to DiagRedact.url(url), "耗时" to elapsed()),
                            )
                        }

                        override fun onReceivedError(view: WebView?, req: WebResourceRequest?, error: WebResourceError?) {
                            val request = req ?: return
                            if (!request.isForMainFrame) return
                            val diagnosis = if (error?.description?.contains("cleartext", ignoreCase = true) == true)
                                Diagnosis.CLEARTEXT_BLOCKED else Diagnosis.NETWORK_OR_VPN
                            Diagnostics.fail(app, "页面加载", diagnosis.advice, mapOf(
                                "地址" to DiagRedact.url(request.url.toString()), "错误码" to (error?.errorCode ?: 0).toString(),
                                "分类" to diagnosis.name, "耗时" to elapsed(),
                            ))
                            message = diagnosis.advice
                        }

                        override fun onReceivedHttpError(view: WebView?, req: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                            val request = req ?: return
                            if (!request.isForMainFrame) return
                            Diagnostics.warn(
                                app, "页面加载", "HTTP ${errorResponse?.statusCode}",
                                mapOf("地址" to DiagRedact.url(request.url.toString()), "HTTP" to errorResponse?.statusCode.toString(), "耗时" to elapsed()),
                            )
                        }

                        @SuppressLint("WebViewClientOnReceivedSslError")
                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            // 证书有问题一律不继续，只记下来
                            handler?.cancel()
                            Diagnostics.fail(
                                app, "页面加载", "证书校验失败，已停止加载",
                                mapOf("地址" to DiagRedact.url(error?.url), "耗时" to elapsed(), "类型" to (error?.primaryError ?: -1).toString()),
                            )
                            message = "这个页面的安全证书校验没通过，App 已停止加载。"
                        }
                    }
                    val target = this
                    SchoolPrefs.clearWebSession {
                        if (session.isOpen()) {
                            webView = target
                            target.loadUrl(school.entryUrl)
                        }
                    }
                    created = this
                }
            },
        )
        Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).background(colors.surface)
            .verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (school.system != EduSystem.TIMETABLEPLUS) {
                Text(if (manual) "收起并改用自动识别  ▴" else "指定学年/学期  ▾",
                    color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().bouncyClick(pressedScale = 0.98f) {
                        if (!busy) { manual = !manual; message = null }
                    }.padding(vertical = 8.dp))
            }
            message?.let {
                Text(it, fontSize = 12.5.sp, lineHeight = 18.sp, color = colors.mustInk)
                Spacer(Modifier.height(8.dp))
            }
            if (manual) {
                TermPicker(school, choices, target, busy) { target = it }
                Spacer(Modifier.height(8.dp))
            }
            if (school.system == EduSystem.TIMETABLEPLUS) {
                // 西浦：先读当前页面找个人课表编号，再联网读接口。编号只在 SchoolImporter.xjtlu 里用，不经过这里
                SheetButton(if (busy) "正在读取…" else "读取课表", primary = true) {
                    val w = webView ?: return@SheetButton
                    if (busy) return@SheetButton
                    busy = true
                    message = null
                    val ua = w.settings.userAgentString.orEmpty()
                    w.evaluateJavascript(SchoolImporter.XJTLU_SCRIPT) { raw ->
                        scope.launch {
                            try {
                                val r = withContext(Dispatchers.IO) {
                                    Diagnostics.attempt(app, school, "个人课表") { SchoolImporter.xjtlu(app, school, raw, ua, session) }
                                }
                                finish(r)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                handleFailure(e)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    SheetButton(when {
                        busy -> "正在读取…"
                        manual && empty != null -> "按所选学期重新读取"
                        manual -> "读取所选学期"
                        else -> "读取课表"
                    }, primary = true) {
                        if (busy) return@SheetButton
                        val w = webView ?: return@SheetButton
                        val ua = w.settings.userAgentString.orEmpty()
                        val selected = target.takeIf { manual }
                        if (selected != null && selected.termCode.isBlank()) {
                            message = "请输入教务页面的学期编号，或收起选择器改用自动识别。"
                            return@SheetButton
                        }
                        val useHttp = w.url?.startsWith("http://jwxt.shu.edu.cn/", true) == true
                        busy = true
                        message = null
                        scope.launch {
                            try {
                                val r = withContext(Dispatchers.IO) {
                                    Diagnostics.attempt(app, school, "教务接口", selected) {
                                        SchoolImporter.auto(app, school, ua, session, useHttp, selected)
                                    }
                                }
                                finish(r)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                handleFailure(e)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    SheetButton("读取当前页面", primary = false) {
                        val w = webView ?: return@SheetButton
                        if (busy) return@SheetButton
                        busy = true
                        message = null
                        Diagnostics.info(app, "读取当前页面", "开始")
                        w.evaluateJavascript(SchoolImporter.pageScript(app)) { raw ->
                            scope.launch {
                                try {
                                    val r = withContext(Dispatchers.Default) {
                                        Diagnostics.attempt(app, school, "读取当前页面") { SchoolImporter.fromPage(app, school, raw) }
                                    }
                                    finish(r)
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    handleFailure(e)
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TermPicker(school: School, options: TermOptions, target: TermOverride, busy: Boolean, onSelect: (TermOverride) -> Unit) {
    val colors = LocalKbColors.current
    if (options.terms.isEmpty()) {
        val eams = school.system == EduSystem.EAMS
        Text(if (eams) "填学校的 semester.id，或在教务中切换学期后读取当前页面。"
            else "仅部分学校支持 planCode。请核对返回学期，或在教务切换后读取课表 JSON。", color = colors.muted, fontSize = 12.sp)
        OutlinedTextField(value = target.termCode, onValueChange = { value ->
            if (value.matches(if (eams) Regex("[0-9]{0,12}") else Regex("[A-Za-z0-9_-]{0,32}"))) onSelect(target.copy(termCode = value))
        }, enabled = !busy, label = { Text(if (eams) "学期编号 semester.id" else "教学计划编号 planCode") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (options.years.isNotEmpty()) Box(Modifier.weight(1.2f)) {
            TermMenu(options.years, target.yearCode, busy) { onSelect(target.copy(yearCode = it)) }
        }
        Box(Modifier.weight(1f)) {
            TermMenu(options.terms, target.termCode, busy) { onSelect(target.copy(termCode = it)) }
        }
    }
}

@Composable
private fun TermMenu(options: List<TermOption>, code: String, busy: Boolean, onSelect: (String) -> Unit) {
    val colors = LocalKbColors.current
    var expanded by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.code == code }?.label ?: code.ifBlank { "选择学期" }
    Box {
        Text("$label ▾", fontSize = 13.sp, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.bg)
                .bouncyClick(pressedScale = 0.98f) { if (!busy) expanded = true }.padding(12.dp))
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, containerColor = colors.surface,
            modifier = Modifier.heightIn(max = 320.dp)) {
            options.forEach { item ->
                DropdownMenuItem(text = { Text(item.label + if (item.selected) "（教务默认）" else "",
                    color = if (item.code == code) colors.accent else colors.text) },
                    onClick = { expanded = false; onSelect(item.code) })
            }
        }
    }
}

// ---------------------------------------------------------------- 确认导入

private val DAY_NAMES = listOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")

@Composable
private fun ImportConfirmScreen(
    school: School,
    result: ParseResult,
    refreshing: Boolean,
    saving: Boolean,
    errorMessage: String?,
    onSave: (JSONObject) -> Unit,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val colors = LocalKbColors.current
    val context = LocalContext.current
    val today = remember { LocalDate.now(top.nyqking.kb.SCHOOL_ZONE) }
    val data = result.data
    val guessed = remember(result) { TermStart.guessWeek(data, today) }
    var week by remember(result) { mutableIntStateOf(guessed) }
    val hasCalendar = data.optJSONObject("calendar")?.optString("start")?.isNotEmpty() == true
    val hasPeriods = remember(result) {
        val schedule = top.nyqking.kb.Schedule.parse(JSONObject().put("data", data))
        schedule.periodSource == top.nyqking.kb.Schedule.PeriodSource.SCHOOL
    }
    BackHandler(onBack = onBack)

    val term = data.optJSONObject("term")
    val termLabel = term?.let {
        val y = it.optString("xnm").toIntOrNull()
        val idx = when (it.optString("xqm")) { "12" -> 2; "16" -> 3; else -> 1 }
        if (y != null) "$y-${y + 1} 学年第 $idx 学期" else null
    } ?: "未知学期"
    val preview = remember(result) {
        val arr = data.optJSONArray("courses")
        val rows = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }
            .sortedWith(compareBy({ it.optInt("day") }, { it.optInt("startSection") }))
        rows to rows.map { it.optString("name") }.distinct().size
    }

    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding()) {
        TopBar("确认导入", school.level.badge, onBack, listOf("诊断与反馈" to onOpenDiagnostics))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Card {
                Text(school.name, fontSize = 13.sp, color = colors.muted)
                Text(termLabel, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                Spacer(Modifier.height(4.dp))
                Text(
                    "读到 ${preview.second} 门课，共 ${preview.first.size} 个上课时段",
                    fontSize = 13.sp, color = colors.text, style = TabNumStyle,
                )
                Text(
                    (if (hasPeriods) "已读到每节课的时间" else "作息待确认，缺失节次将按估算时间显示") +
                        " · " + (if (hasCalendar) "已读到开学日期" else "没读到开学日期"),
                    fontSize = 12.sp, color = if (hasPeriods) colors.muted else colors.mustInk,
                )
            }
            if (result.warnings.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Card {
                    Text("需要留意", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.mustInk)
                    result.warnings.forEach { Text("· $it", fontSize = 12.5.sp, lineHeight = 18.sp, color = colors.text) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Card {
                Text("今天是第几周？", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Text(
                    if (hasCalendar) "按学校给的开学日期算出来的，不对可以改。" else "学校页面没给开学日期，请按实际情况调整。",
                    fontSize = 12.sp, color = colors.muted,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepButton("−") { if (week > 1) week-- }
                    Text(
                        "第 $week 周", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.text, style = TabNumStyle,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                    StepButton("+") { if (week < 30) week++ }
                }
            }
            Spacer(Modifier.height(10.dp))
            Card {
                Text("课程预览（核对一下有没有错位）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Spacer(Modifier.height(6.dp))
                preview.first.take(40).forEach { c ->
                    Text(
                        "${DAY_NAMES.getOrElse(c.optInt("day")) { "?" }} 第${c.optInt("startSection")}-${c.optInt("endSection")}节  ${c.optString("name")}" +
                            c.optString("room").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty() +
                            c.optString("note").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty() +
                            c.optString("weeksText").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                        fontSize = 12.5.sp, lineHeight = 18.sp, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (preview.first.size > 40) Text("…还有 ${preview.first.size - 40} 条", fontSize = 12.sp, color = colors.muted)
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 16.dp, vertical = 12.dp)) {
            errorMessage?.let {
                Text(it, fontSize = 12.5.sp, color = colors.mustInk)
                Spacer(Modifier.height(8.dp))
            }
            if (refreshing) {
                Text("仅限原账号和校区。更新会沿用本机笔记与调课，换账号或校区请先备份并退出。", fontSize = 13.sp, color = colors.mustInk)
            }
            SheetButton(if (saving) "正在保存…" else if (refreshing) "确认是同一账号和校区，更新课表" else "保存到课表", primary = true) {
                if (saving) return@SheetButton
                val copy = JSONObject(data.toString())
                if (!hasCalendar || week != guessed) TermStart.apply(copy, today, week)
                Diagnostics.info(
                    context.applicationContext, "确认导入", "保存课表",
                    mapOf("周次" to week.toString(), "改过周次" to (week != guessed).toString(), "课程数" to preview.first.size.toString()),
                )
                onSave(copy)
            }
            Spacer(Modifier.height(8.dp))
            SheetButton("课表不对，返回重新读取", primary = false, onClick = onBack)
        }
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    val colors = LocalKbColors.current
    Box(
        modifier = Modifier.size(40.dp).clip(CircleShape).background(colors.accentSoft)
            .bouncyClick(pressedScale = 0.9f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.accent) }
}

// ---------------------------------------------------------------- 诊断

private val EVENT_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

@Composable
fun DiagnosticsScreen(school: School?, onBack: () -> Unit, onShowToast: (String) -> Unit) {
    val colors = LocalKbColors.current
    val context = LocalContext.current
    val app = context.applicationContext
    var events by remember { mutableStateOf(Diagnostics.events(app)) }
    var expanded by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    fun copyReport() {
        val report = Diagnostics.report(app, school)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("课表诊断报告", report))
        onShowToast("诊断报告已复制，可以直接粘贴发给开发者")
    }

    fun shareReport() {
        val report = Diagnostics.report(app, school)
        runCatching {
            val file = Diagnostics.reportFile(app)
            file.parentFile?.mkdirs()
            file.writeText(report)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "课表多校测试版诊断报告")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newUri(context.contentResolver, "脱敏诊断报告", uri)
            context.startActivity(Intent.createChooser(send, "分享脱敏诊断文件"))
        }
            .onFailure { onShowToast("没有可以分享的应用，已改为复制"); copyReport() }
    }

    Column(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().navigationBarsPadding()) {
        TopBar("诊断与反馈", null, onBack, emptyList())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Card {
                Text("最近一次导入", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                Spacer(Modifier.height(6.dp))
                Text(DiagReport.summary(events), fontSize = 13.sp, lineHeight = 20.sp, color = colors.text)
                Spacer(Modifier.height(10.dp))
                Text("已自动移除学号、姓名、密码、Cookie 与认证票据，仅本机保存、不会自动上传。分享前可展开查看详情。",
                    fontSize = 12.5.sp, lineHeight = 18.sp, color = colors.muted)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) { SheetButton("复制文字报告", primary = true) { copyReport() } }
                    Box(Modifier.weight(1f)) { SheetButton("分享脱敏文件", primary = false) { shareReport() } }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text((if (expanded) "收起" else "展开") + "时间线与结构指纹（${events.size} 条）", fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold, color = colors.accent,
                    modifier = Modifier.weight(1f).bouncyClick(pressedScale = 0.98f) { expanded = !expanded }.padding(vertical = 10.dp))
                Text(
                    "清空记录", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.accent,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).bouncyClick(pressedScale = 0.9f) {
                        Diagnostics.clear(app)
                        events = Diagnostics.events(app)
                    }.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            if (events.isEmpty()) {
                Text("还没有记录。去选学校、登录、读取课表后，这里会出现每一步的情况。", fontSize = 12.5.sp, color = colors.muted)
            }
            if (expanded) events.asReversed().forEach { e ->
                val tone = when (e.level) {
                    DiagEvent.Level.FAIL -> colors.mustInk
                    DiagEvent.Level.WARN -> colors.mustInk
                    DiagEvent.Level.OK -> colors.accent
                    DiagEvent.Level.INFO -> colors.muted
                }
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("[${e.level.tag}]", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = tone)
                        Spacer(Modifier.width(6.dp))
                        Text(e.step, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.text, modifier = Modifier.weight(1f))
                        Text(EVENT_TIME.format(Instant.ofEpochMilli(e.at)), fontSize = 11.sp, color = colors.muted, style = TabNumStyle)
                    }
                    Text("${e.session}  ${e.level.name} · ${e.elapsedMs} ms  ${e.message}", fontSize = 12.5.sp, lineHeight = 17.sp, color = colors.text)
                    if (e.details.isNotEmpty()) {
                        Text(
                            e.details.entries.joinToString(" · ") { "${it.key} ${it.value}" },
                            fontSize = 11.5.sp, lineHeight = 16.sp, color = colors.muted,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
