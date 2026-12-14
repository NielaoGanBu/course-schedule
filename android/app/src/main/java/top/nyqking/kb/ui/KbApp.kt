package top.nyqking.kb.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.ContextCompat
import top.nyqking.kb.GradesMath
import top.nyqking.kb.NextClassTile
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import top.nyqking.kb.CourseDraft
import top.nyqking.kb.CourseEditor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import top.nyqking.kb.Agenda
import top.nyqking.kb.AgendaItem
import top.nyqking.kb.AppearanceSettings
import top.nyqking.kb.AppearanceStore
import top.nyqking.kb.BuildConfig
import top.nyqking.kb.Friends
import top.nyqking.kb.GradesStore
import top.nyqking.kb.LoginCredentials
import top.nyqking.kb.KeepAlive
import top.nyqking.kb.CalendarExport
import top.nyqking.kb.ClassReminders
import top.nyqking.kb.ClassSession
import top.nyqking.kb.MustAlarm
import top.nyqking.kb.Schedule
import top.nyqking.kb.ScheduleApi
import top.nyqking.kb.ScheduleDiff
import top.nyqking.kb.ScheduleStore
import top.nyqking.kb.SchoolCalendar
import top.nyqking.kb.WidgetUpdater
import top.nyqking.kb.schoolTime
import java.time.ZonedDateTime
import top.nyqking.kb.school.DiagRedact
import top.nyqking.kb.school.Diagnostics
import top.nyqking.kb.school.SchoolPrefs
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class MainTab { TODAY, WEEK, TOOLS }

private fun MainTab.page(): Int = when (this) {
    MainTab.TODAY -> 0
    MainTab.WEEK -> 1
    MainTab.TOOLS -> 2
}

/** 课表、标记或校历变了以后：小组件、课前提醒、上课状态、系统日历全部跟上 */
private suspend fun afterDataChanged(app: Context, syncCalendar: Boolean = true) = withContext(Dispatchers.IO) {
    WidgetUpdater.updateAll(app)
    ClassReminders.reschedule(app)
    ClassSession.sync(app)
    if (syncCalendar) CalendarExport.resyncIfEnabled(app)
}

@Composable
fun KbApp(
    initialSaved: ScheduleStore.Saved?,
    appearance: AppearanceSettings = AppearanceSettings(),
    onUpdateAppearance: (AppearanceSettings) -> Unit = {},
    requestedTab: MainTab? = null,
    onConsumeRequestedTab: () -> Unit = {},
    requestedShare: String? = null,
    onConsumeShare: () -> Unit = {},
    onCheckUpdate: () -> Unit,
    onShowToast: (String) -> Unit,
    resumeCount: Int = 0,
    keepAliveHint: Boolean = false,
    onConsumeKeepAliveHint: () -> Unit = {},
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val colors = LocalKbColors.current
    val scope = rememberCoroutineScope()

    var saved by remember { mutableStateOf(initialSaved) }
    var showLogin by rememberSaveable { mutableStateOf(initialSaved == null) }
    var chosenWeek by rememberSaveable { mutableStateOf<Int?>(null) }
    var detailSelection by remember { mutableStateOf<CourseSelection?>(null) }
    var showReminderSheet by remember { mutableStateOf(false) }
    var reminderSettings by remember { mutableStateOf(ClassReminders.readSettings(appContext)) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var scheduleChanges by remember { mutableStateOf<List<ScheduleDiff.Change>?>(null) }
    var showCalendarSheet by remember { mutableStateOf(false) }
    var showHolidaySheet by remember { mutableStateOf(false) }
    var agenda by remember { mutableStateOf(Agenda.load(appContext)) }
    var showExams by remember { mutableStateOf(false) }
    // 日程与作业：first 是要编辑的条目，second 是从课程详情带过来的课名
    var agendaSheet by remember { mutableStateOf<Pair<AgendaItem?, String?>?>(null) }
    var shareScope by remember { mutableStateOf<Int?>(null) }
    var showCompare by remember { mutableStateOf(false) }
    var importPayload by remember { mutableStateOf<String?>(null) }
    // v2.0 新弹层状态
    // 手动加课 / 编辑自定义课的草稿；面板顶部在屏幕上的位置，用来让周课表把虚线块滚到面板上方
    var courseDraft by remember { mutableStateOf<CourseDraft?>(null) }
    var panelTopPx by remember { mutableStateOf<Float?>(null) }
    var freshGroup by remember { mutableStateOf<String?>(null) }
    var undoAction by remember { mutableStateOf<UndoAction?>(null) }
    // 「我的」整页：meAnim 0→1 是推入进度，meBack 是预测性返回时手指拖动的进度
    var showMe by rememberSaveable { mutableStateOf(false) }
    val meAnim = remember { Animatable(0f) }
    val meBack = remember { Animatable(0f) }
    var overrideSelection by remember { mutableStateOf<Pair<Schedule.Course, Int>?>(null) }
    var showGrades by remember { mutableStateOf(false) }
    var showFreeRooms by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    // 后台运行面板：null 关着；true 是“小组件没按时刷新”自动弹出的，false 是从「我的」点进来的
    var keepAliveSheet by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(keepAliveHint) {
        if (keepAliveHint) {
            if (keepAliveSheet == null) keepAliveSheet = true
            onConsumeKeepAliveHint()
        }
    }

    LaunchedEffect(requestedShare) {
        if (requestedShare != null) {
            importPayload = requestedShare
            onConsumeShare()
        }
    }

    fun agendaChanged() {
        agenda = Agenda.load(appContext)
        scope.launch { afterDataChanged(appContext, syncCalendar = false) }
    }

    // 回到前台时重读待办：小组件上勾掉的待办要马上反映到今天页
    LaunchedEffect(resumeCount) {
        if (resumeCount > 1) agenda = withContext(Dispatchers.IO) { Agenda.load(appContext) }
    }

    // 校历（放假 / 调休）每 12 小时最多联网更新一次，有变化就重读课表
    LaunchedEffect(saved?.schedule?.isUsst) {
        if (saved?.schedule?.isUsst != true) return@LaunchedEffect
        val changed = withContext(Dispatchers.IO) { runCatching { SchoolCalendar.refresh(appContext) }.getOrDefault(false) }
        if (changed) {
            saved = withContext(Dispatchers.IO) { ScheduleStore.read(appContext) }
            afterDataChanged(appContext)
        }
    }

    var loginLoading by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(
        initialPage = requestedTab?.page() ?: 0,
        pageCount = { 3 },
    )

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            val target = requestedTab.page()
            pagerState.animateScrollToPage(
                page = target,
                animationSpec = spring(dampingRatio = 0.76f, stiffness = 360f),
            )
            detailSelection = null
            onConsumeRequestedTab()
        }
    }

    // 每分钟准点刷新当前时间，仅局部重组倒计时与节次尺，不重置滚动位置
    var now by remember { mutableStateOf(ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES)) }
    LaunchedEffect(Unit) {
        while (true) {
            val waitMs = 60_000L - (System.currentTimeMillis() % 60_000L) + 150L
            delay(waitMs)
            now = ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        }
    }

    DisposableEffect(appContext) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                now = ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES)
            }
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { appContext.unregisterReceiver(receiver) }
    }
    val schoolNow = now.schoolTime()

    // 返回键：先关弹层，再从“更新课表”返回课表
    BackHandler(
        enabled = keepAliveSheet != null || showBackup || showAppearance || showFreeRooms || showGrades || overrideSelection != null || courseDraft != null ||
            showExams || agendaSheet != null || shareScope != null || showCompare || importPayload != null ||
            showReminderSheet || showCalendarSheet || showHolidaySheet || scheduleChanges != null || detailSelection != null || (showLogin && saved != null),
    ) {
        when {
            keepAliveSheet != null -> keepAliveSheet = null
            showBackup -> showBackup = false
            showAppearance -> showAppearance = false
            showFreeRooms -> showFreeRooms = false
            showGrades -> showGrades = false
            overrideSelection != null -> overrideSelection = null
            // 返回键：先把整页编辑器收回快速面板（新课），再关掉
            courseDraft != null -> courseDraft = courseDraft?.let { d ->
                if (d.expanded && d.groupId == null) d.copy(expanded = false) else null
            }
            importPayload != null -> importPayload = null
            shareScope != null -> shareScope = null
            showCompare -> showCompare = false
            agendaSheet != null -> agendaSheet = null
            showExams -> showExams = false
            scheduleChanges != null -> scheduleChanges = null
            showHolidaySheet -> showHolidaySheet = false
            showCalendarSheet -> showCalendarSheet = false
            showReminderSheet -> showReminderSheet = false
            detailSelection != null -> detailSelection = null
            showLogin && saved != null && !loginLoading -> {
                showLogin = false
                loginError = null
            }
        }
    }

    fun performFetch(username: String, passwordToSave: String? = null, request: () -> JSONObject) {
        if (loginLoading) return
        if (saved != null && saved?.username != username) {
            loginError = "切换学号请先备份并退出当前账号"
            return
        }
        scope.launch {
            loginLoading = true
            loginError = null
            try {
                val previous = saved
                val data = withContext(Dispatchers.IO) { request() }
                if (saved?.username != previous?.username || !showLogin) return@launch
                val (updated, remembered) = withContext(Dispatchers.IO) {
                    val stored = ScheduleStore.save(appContext, data, username)
                    val savedPassword = passwordToSave != null && LoginCredentials.save(appContext, username, passwordToSave)
                    stored to savedPassword
                }
                saved = updated
                chosenWeek = null
                undoAction = null
                showLogin = false
                if (data.optBoolean("examsStale")) onShowToast("考试信息更新失败，暂用上次记录")
                // 同一个账号重新读取：告诉用户哪里变了
                if (previous != null && previous.username == username) {
                    val diff = ScheduleDiff.compute(previous.schedule, updated.schedule)
                    if (diff.isEmpty()) onShowToast("课表已更新，和上次相比没有变化") else scheduleChanges = diff
                }
                if (passwordToSave != null && !remembered) onShowToast("课表已更新，但未能保存密码")
                afterDataChanged(appContext)
                if (BuildConfig.MULTI_SCHOOL) {
                    Diagnostics.ok(appContext, "保存课表", "已保存", mapOf("课程数" to updated.schedule.courses.count { !it.isCustom }.toString()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ScheduleApi.Rejected) {
                loginError = e.message.orEmpty().ifBlank { "登录被拒绝，请检查学号和密码。" }
                if (BuildConfig.MULTI_SCHOOL) Diagnostics.fail(appContext, "保存课表", loginError.orEmpty())
            } catch (e: Exception) {
                loginError = "暂时无法读取课表，请检查网络后重试。"
                if (BuildConfig.MULTI_SCHOOL) Diagnostics.fail(appContext, "保存课表", "${e.javaClass.simpleName}：${e.message.orEmpty()}")
            } finally {
                loginLoading = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        val currentSaved = saved
        if ((showLogin || currentSaved == null) && BuildConfig.MULTI_SCHOOL) {
            MultiSchoolEntry(
                savedUsername = currentSaved?.username,
                savedScheduleId = currentSaved?.schedule?.scheduleId,
                isRefreshing = currentSaved != null,
                lastSavedAt = currentSaved?.savedAt,
                loading = loginLoading,
                errorMessage = loginError,
                onServerSubmit = { u, p, rememberPassword ->
                    performFetch(u, p.takeIf { rememberPassword }) {
                        Diagnostics.info(appContext, "上理服务器登录", "开始", mapOf("学号" to DiagRedact.account(u)))
                        try {
                            ScheduleApi.login(u, p).also { data ->
                                Diagnostics.ok(appContext, "上理服务器登录", "已返回课表", mapOf("课程数" to (data.optJSONArray("courses")?.length() ?: 0).toString()))
                            }
                        } catch (e: Exception) {
                            Diagnostics.fail(appContext, "上理服务器登录", "${e.javaClass.simpleName}：${e.message.orEmpty()}")
                            throw e
                        }
                    }
                },
                onImport = { u, data -> performFetch(u) { data } },
                onCancelRefresh = if (currentSaved != null) {
                    { if (!loginLoading) { showLogin = false; loginError = null } }
                } else {
                    null
                },
                onCheckUpdate = onCheckUpdate,
                onLoadDemo = if (BuildConfig.DEBUG) {
                    { performFetch("") { ScheduleApi.demo() } }
                } else {
                    null
                },
                onShowToast = onShowToast,
            )
        } else if (showLogin || currentSaved == null) {
            LoginScreen(
                initialUsername = currentSaved?.username.orEmpty(),
                isRefreshing = currentSaved != null,
                lastSavedAt = currentSaved?.savedAt,
                loading = loginLoading,
                errorMessage = loginError,
                onSubmit = { username, password, rememberPassword ->
                    performFetch(username, password.takeIf { rememberPassword }) { ScheduleApi.login(username, password) }
                },
                onForgetPassword = { LoginCredentials.forget(appContext) },
                onCancelRefresh = if (currentSaved != null) {
                    { if (!loginLoading) { showLogin = false; loginError = null } }
                } else {
                    null
                },
                onCheckUpdate = onCheckUpdate,
                onLoadDemo = if (BuildConfig.DEBUG) {
                    { performFetch("") { ScheduleApi.demo() } }
                } else {
                    null
                },
            )
        } else {
            val schedule = currentSaved.schedule
            val activeWeek = (chosenWeek ?: schedule.currentDisplayWeek(schoolNow.toLocalDate()))
                .coerceIn(1, schedule.maxWeek)

            // 工具页的数据：成绩只读本机缓存，查完成绩、导入同学后刷新
            val toolsState by androidx.compose.runtime.produceState(ToolsState(null, 0), showGrades, showCompare, importPayload, saved) {
                value = withContext(Dispatchers.IO) { ToolsState(
                    gpa = GradesStore.load(appContext)?.items?.takeIf { it.isNotEmpty() }?.let { GradesMath.summarize(it) },
                    friendCount = runCatching { Friends.load(appContext).size }.getOrDefault(0),
                ) }
            }
            // 工具页的卡片只在第一次切过去时错峰入场；之后来回切换保留原样，不再整页重播
            var toolsEnterKey by rememberSaveable { mutableIntStateOf(0) }
            LaunchedEffect(pagerState.settledPage) { if (pagerState.settledPage == 2 && toolsEnterKey == 0) toolsEnterKey = 1 }
            // 「我的」展开时，底下的课表微微缩小后退，形成景深
            val baseShift: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
                val k = meAnim.value.coerceIn(0f, 1f) * (1f - meBack.value)
                val sc = 1f - 0.045f * k
                scaleX = sc
                scaleY = sc
            }

            // 底栏玻璃要“透过去”看到的内容：三个页面（Android 12 以下为 null，底栏画老样式）
            val glassBackdrop = rememberGlassBackdrop()

            // 全屏左右滑动切页 + 微微景深缩放，与底部液态玻璃果冻水滴 1:1 实时联动
            HorizontalPager(
                state = pagerState,
                // 三页始终都留在内存里：切页时不销毁重建，滚动位置、展开状态和入场动画都不会重来
                beyondViewportPageCount = 2,
                modifier = Modifier
                    .fillMaxSize()
                    .glassBackdropSource(glassBackdrop, colors.bg)
                    .graphicsLayer(baseShift),
            ) { page ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // 在绘制阶段读滑动进度：只重画这一层，页面内容不跟着每帧重组
                            val pageOffset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                .coerceIn(0f, 1f)
                            val s = 1f - 0.032f * pageOffset
                            scaleX = s
                            scaleY = s
                            alpha = 1f - 0.14f * pageOffset
                        },
                ) {
                    if (page == 0) {
                        TodayScreen(
                            saved = currentSaved,
                            now = now,
                            remindersEnabled = reminderSettings.enabled && ClassReminders.hasNotificationPermission(appContext),
                            onOpenReminders = { showReminderSheet = true },
                            onOpenSlot = { slot -> detailSelection = CourseSelection(slot) },
                            onRefresh = { loginError = null; showLogin = true },
                            onOpenMe = { showMe = true },
                            agenda = agenda,
                            onOpenExams = { showExams = true },
                            onOpenAgenda = { item -> agendaSheet = item to null },
                            onToggleDone = { item ->
                                runCatching { Agenda.setDone(appContext, item.id, !item.done) }
                                agendaChanged()
                            },
                        )
                    } else if (page == 2) {
                        ToolsScreen(
                            schedule = schedule,
                            now = now,
                            agenda = agenda,
                            state = toolsState,
                            enterKey = toolsEnterKey,
                            onOpenExams = { showExams = true },
                            onOpenGrades = {
                                if (BuildConfig.MULTI_SCHOOL && currentSaved.username.startsWith("@")) {
                                    onShowToast("成绩查询目前只支持上海理工大学")
                                } else {
                                    showGrades = true
                                }
                            },
                            onOpenAgenda = { agendaSheet = null to null },
                            onOpenFreeRooms = {
                                if (BuildConfig.MULTI_SCHOOL && currentSaved.username.startsWith("@")) {
                                    onShowToast("空教室查询目前只支持上海理工大学")
                                } else {
                                    showFreeRooms = true
                                }
                            },
                            onOpenCompare = { showCompare = true },
                            onOpenShare = { shareScope = 0 },
                            onOpenHolidays = { showHolidaySheet = true },
                        )
                    } else {
                        WeekScreen(
                            saved = currentSaved,
                            week = activeWeek,
                            now = schoolNow,
                            onChangeWeek = { chosenWeek = it },
                            onOpenCourse = { c, w -> detailSelection = CourseSelection(c, w) },
                            agenda = agenda,
                            draft = courseDraft,
                            onAddAt = { slot ->
                                val d = courseDraft
                                courseDraft = d?.withActive(slot)
                                    ?: CourseDraft(slots = listOf(slot), weeks = CourseEditor.defaultWeeks(schedule, schoolNow))
                            },
                            onQuickAdd = {
                                val weeks = CourseEditor.defaultWeeks(schedule, schoolNow)
                                courseDraft = CourseDraft(slots = listOf(CourseEditor.nextFreeSlot(schedule, schoolNow, weeks)), weeks = weeks)
                            },
                            // 面板展开成整页时盖住了整个课表，不用再滚
                            obscuredFromY = panelTopPx.takeIf { courseDraft?.expanded == false },
                            freshGroup = freshGroup,
                        )
                    }
                }
            }

            // 底部液态玻璃 + 果冻滑动切换条：点按、拖拽 Dock、或直接左右滑屏都能实时丝滑联动
            LiquidGlassDock(
                selectedIndex = pagerState.currentPage,
                labels = listOf("今天", "周课表", "工具"),
                externalProgress = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                backdrop = glassBackdrop,
                onSelect = { idx ->
                    scope.launch {
                        pagerState.animateScrollToPage(
                            page = idx,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
                        )
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer(baseShift)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            )

            // 保存草稿：写入本机课表，颜色和备注跟着课程名走；底部给一个“撤销”
            fun saveCourseDraft() {
                val d = courseDraft ?: return
                if (d.name.isBlank()) {
                    courseDraft = d.copy(shake = d.shake + 1)
                    return
                }
                if (d.weeks.isEmpty()) {
                    courseDraft = d.copy(expanded = true)
                    onShowToast("至少选一个周次")
                    return
                }
                val snapshot = runCatching { ScheduleStore.customSnapshot(appContext) }.getOrNull()
                val result = runCatching { ScheduleStore.saveCustomGroup(appContext, d.groupId, d.toCourses()) }.getOrNull()
                if (result == null) {
                    onShowToast("没能保存，请重试。")
                    return
                }
                var updated = result.first
                val name = d.name.trim()
                d.colorIndex?.let { onUpdateAppearance(AppearanceStore.setCourseColor(appContext, name, it)) }
                val oldNote = updated.schedule.courseNotes[name] ?: Schedule.CourseNote()
                if (d.note.trim() != oldNote.memo) {
                    val note = oldNote.copy(memo = d.note.trim())
                    runCatching { ScheduleStore.saveNote(appContext, name, note.takeIf { !it.isEmpty }) }.getOrNull()?.let { updated = it }
                }
                saved = updated
                courseDraft = null
                freshGroup = result.second
                scope.launch {
                    afterDataChanged(appContext)
                    delay(1600)
                    freshGroup = null
                }
                val thisWeek = updated.schedule.weekOf(schoolNow.toLocalDate())
                val suffix = when {
                    thisWeek == null || thisWeek in d.weeks -> ""
                    else -> d.weeks.filter { it > thisWeek }.minOrNull()?.let { "，第 $it 周开始" } ?: "，选的周次都已经过去了"
                }
                undoAction = UndoAction(
                    message = (if (d.groupId == null) "已添加「$name」" else "已保存「$name」") + suffix,
                    undo = snapshot?.let { snap ->
                        {
                            runCatching { ScheduleStore.restoreCustom(appContext, snap) }.getOrNull()?.let { saved = it }
                            scope.launch { afterDataChanged(appContext) }
                        }
                    },
                )
            }

            fun deleteCourseGroup(d: CourseDraft) {
                val group = d.groupId ?: return
                val snapshot = runCatching { ScheduleStore.customSnapshot(appContext) }.getOrNull()
                val updated = runCatching { ScheduleStore.deleteCustomGroup(appContext, group) }.getOrNull()
                if (updated == null) {
                    onShowToast("没能删除，请重试。")
                    return
                }
                saved = updated
                courseDraft = null
                scope.launch { afterDataChanged(appContext) }
                undoAction = UndoAction(
                    message = "已删除「${d.name.trim()}」",
                    undo = snapshot?.let { snap ->
                        {
                            runCatching { ScheduleStore.restoreCustom(appContext, snap) }.getOrNull()?.let { saved = it }
                            scope.launch { afterDataChanged(appContext) }
                        }
                    },
                )
            }

            // 加课面板：贴底，不是模态弹层，打开时仍能点周课表的空白格子改时间
            val lastDraft = remember { mutableStateOf<CourseDraft?>(null) }
            SideEffect { if (courseDraft != null) lastDraft.value = courseDraft }
            LaunchedEffect(courseDraft == null) { if (courseDraft == null) panelTopPx = null }
            val roomSuggestions = remember(schedule) {
                schedule.courses.map { it.room.trim() }.filter { hasValidRoom(it) }
                    .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).map { it.key }
            }
            AnimatedVisibility(
                visible = courseDraft != null,
                enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 300f)) { it } + fadeIn(tween(120)),
                exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(180)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                val d = courseDraft ?: lastDraft.value
                if (d != null) {
                    val tintCount = colors.courseTints.size.coerceAtLeast(1)
                    val autoColor = appearance.courseColors[d.name.trim()] ?: (abs(d.name.trim().hashCode()) % tintCount)
                    AddCoursePanel(
                        draft = d,
                        schedule = schedule,
                        roomSuggestions = roomSuggestions,
                        autoColorIndex = autoColor,
                        update = { f -> courseDraft = courseDraft?.let(f) },
                        onSave = { saveCourseDraft() },
                        onDelete = if (d.groupId != null) { { deleteCourseGroup(d) } } else null,
                        onDismiss = { courseDraft = null },
                        modifier = Modifier.onGloballyPositioned { panelTopPx = it.boundsInWindow().top },
                    )
                }
            }

            UndoSnackbar(
                action = undoAction,
                onDone = { undoAction = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 84.dp),
            )

            // 「我的」：从右上角头像处展开（缩放 + 圆角收成整页）；预测性返回时跟着手指缩小，松手过线就收回去
            LaunchedEffect(showMe) {
                if (showMe) meBack.snapTo(0f)
                meAnim.animateTo(
                    if (showMe) 1f else 0f,
                    if (showMe) spring(dampingRatio = 0.84f, stiffness = 420f) else spring(dampingRatio = 1f, stiffness = 520f),
                )
                if (!showMe) meBack.snapTo(0f)
            }
            PredictiveBackHandler(enabled = showMe && courseDraft == null && keepAliveSheet == null) { progress ->
                try {
                    progress.collect { e -> meBack.snapTo(e.progress) }
                    showMe = false
                } catch (e: CancellationException) {
                    scope.launch { meBack.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 420f)) }
                    throw e
                }
            }
            // 只在“出现 / 消失”这一刻重组，动画过程中的每一帧都在 graphicsLayer 里处理
            val meVisible by remember { derivedStateOf { showMe || meAnim.value > 0.001f } }
            if (meVisible) {
                val remindersOn = reminderSettings.enabled && ClassReminders.hasNotificationPermission(appContext)
                val keepAlive = remember(resumeCount, keepAliveSheet) { KeepAlive.status(appContext) }
                val thisWeek = schedule.weekOf(schoolNow.toLocalDate())
                val meStats = listOf(
                    MeStat(
                        "本周",
                        when {
                            thisWeek == null -> "未开学"
                            thisWeek < 1 -> "未开学"
                            schedule.isAfterTerm(schoolNow.toLocalDate()) -> "已结课"
                            else -> "第 $thisWeek 周"
                        },
                    ),
                    MeStat("上课提醒", if (remindersOn) "已开启" else "未开启", good = remindersOn) { showReminderSheet = true },
                    MeStat(
                        "后台运行",
                        if (keepAlive.essentialsOk) "已放行" else "待设置",
                        good = keepAlive.essentialsOk,
                    ) { keepAliveSheet = false },
                )
                val meGroups = listOf(
                    "提醒与后台" to listOf(
                        MeRow(MenuGlyph.BELL, "上课通知提醒", if (remindersOn) "已开启" else "未开启", remindersOn) { showReminderSheet = true },
                        MeRow(
                            MenuGlyph.TILE,
                            "后台运行与小组件",
                            "${keepAlive.score}/4",
                            keepAlive.score == 4,
                        ) { keepAliveSheet = false },
                    ),
                    "外观" to listOf(MeRow(MenuGlyph.APPEARANCE, "外观与主题") { showAppearance = true }),
                    "连接" to listOfNotNull(
                        MeRow(MenuGlyph.EXPORT, "导出到系统日历") { showCalendarSheet = true },
                        if (NextClassTile.canAskToAdd()) {
                            MeRow(MenuGlyph.TILE, "添加下拉快捷开关") {
                                NextClassTile.askToAdd(context, ContextCompat.getMainExecutor(context)) { added ->
                                    when (added) {
                                        true -> onShowToast("已添加，下拉通知栏就能看到下一节课")
                                        false -> Unit
                                        null -> onShowToast("请下拉通知栏 → 编辑快捷开关，把「下一节课」拖进去")
                                    }
                                }
                            }
                        } else {
                            null
                        },
                    ),
                    "数据" to listOf(MeRow(MenuGlyph.BACKUP, "备份与换机迁移") { showBackup = true }),
                    "关于" to listOfNotNull(
                        if (BuildConfig.MULTI_SCHOOL) MeRow(MenuGlyph.SHARE, "诊断与反馈") { showDiagnostics = true } else null,
                        MeRow(MenuGlyph.UPDATE, if (BuildConfig.UPDATES_ENABLED) "检查 App 更新" else "版本", "v${BuildConfig.VERSION_NAME}") { onCheckUpdate() },
                        if (BuildConfig.DEBUG) {
                            MeRow(MenuGlyph.DEMO, "加载演示课表") {
                                showMe = false
                                performFetch("") { ScheduleApi.demo() }
                            }
                        } else {
                            null
                        },
                    ),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = meAnim.value.coerceIn(0f, 1f) * (1f - meBack.value) }
                        .background(Color.Black.copy(alpha = if (colors.dark) 0.32f else 0.18f)),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = meAnim.value
                            val b = meBack.value
                            // 从头像所在的右上角长出来
                            transformOrigin = TransformOrigin(0.9f, 0.04f)
                            val sc = (0.86f + 0.14f * p) * (1f - 0.1f * b)
                            scaleX = sc
                            scaleY = sc
                            alpha = (p * 2.2f).coerceIn(0f, 1f)
                            translationX = b * 24.dp.toPx()
                            val open = (1f - p).coerceIn(0f, 1f)
                            val radius = maxOf(36f * open, 32f * (b * 4f).coerceAtMost(1f))
                            shape = RoundedCornerShape(radius.dp)
                            clip = radius > 0.5f
                            shadowElevation = if (p < 1f || b > 0f) 18.dp.toPx() else 0f
                        },
                ) {
                    MeScreen(
                        username = currentSaved.username,
                        accountTitle = if (BuildConfig.MULTI_SCHOOL) {
                            SchoolPrefs.schoolOfUsername(currentSaved.username)?.let { school ->
                                val source = currentSaved.payload.getJSONObject("data").optString("source")
                                school.name + if (source in listOf("CSV", "HTML", "JSON")) " · 本地导入" else " · 网页导入"
                            }
                        } else {
                            null
                        },
                        savedAt = currentSaved.savedAt,
                        stats = meStats,
                        groups = meGroups,
                        versionName = BuildConfig.VERSION_NAME,
                        onResync = {
                            showMe = false
                            loginError = null
                            showLogin = true
                        },
                        onLogout = { showLogoutConfirm = true },
                        onBack = { showMe = false },
                    )
                }
            }

            // 课程详情底部弹层
            detailSelection?.let { selection ->
                val course = selection.originalCourse
                val week = selection.week
                CourseDetailSheet(
                    schedule = schedule,
                    selection = selection,
                    now = schoolNow,
                    reminderSettings = reminderSettings,
                    onOpenReminders = {
                        detailSelection = null
                        showReminderSheet = true
                    },
                    onSaveMark = { mark ->
                        val updated = runCatching {
                            ScheduleStore.mark(appContext, course, week, mark)
                        }.getOrNull()
                        if (updated == null) {
                            onShowToast("没能保存标记，请重试。")
                        } else {
                            saved = updated
                            scope.launch { afterDataChanged(appContext) }
                        }
                    },
                    onAddTask = {
                        detailSelection = null
                        agendaSheet = null to course.name
                    },
                    onOpenTempOverride = {
                        detailSelection = null
                        overrideSelection = course to week
                    },
                    onEditCustomCourse = if (course.isCustom) {
                        {
                            detailSelection = null
                            courseDraft = CourseEditor.draftFor(schedule, course)
                        }
                    } else {
                        null
                    },
                    onSaveNote = { note ->
                        val updated = runCatching { ScheduleStore.saveNote(appContext, course.name, note) }.getOrNull()
                        if (updated != null) {
                            saved = updated
                            onShowToast(if (note == null) "已清空课程档案" else "已保存课程档案")
                        }
                    },
                    onPickColor = { idx ->
                        onUpdateAppearance(AppearanceStore.setCourseColor(appContext, course.name, idx))
                    },
                    onDismiss = { detailSelection = null },
                )
            }

            overrideSelection?.let { (course, week) ->
                SessionOverrideSheet(
                    course = course,
                    week = week,
                    current = schedule.overrideFor(course, week),
                    onSave = { ov ->
                        val updated = runCatching { ScheduleStore.saveOverride(appContext, course, week, ov) }.getOrNull()
                        if (updated != null) {
                            saved = updated
                            overrideSelection = null
                            scope.launch { afterDataChanged(appContext) }
                            onShowToast(if (ov == null) "已恢复教务原安排" else "已保存第 $week 周临时调课")
                        }
                    },
                    onDismiss = { overrideSelection = null },
                )
            }

            if (showGrades) {
                GradesSheet(
                    initialUsername = currentSaved.username,
                    onShowToast = onShowToast,
                    onDismiss = { showGrades = false },
                )
            }

            if (showFreeRooms) {
                FreeRoomsSheet(
                    schedule = schedule,
                    today = schoolNow.toLocalDate(),
                    initialUsername = currentSaved.username,
                    onShowToast = onShowToast,
                    onDismiss = { showFreeRooms = false },
                )
            }

            if (showAppearance) {
                AppearanceSheet(
                    settings = appearance,
                    onChange = onUpdateAppearance,
                    onDismiss = { showAppearance = false },
                )
            }

            if (showBackup) {
                BackupSheet(
                    onRestored = {
                        saved = ScheduleStore.read(appContext)
                        agenda = Agenda.load(appContext)
                        reminderSettings = ClassReminders.readSettings(appContext)
                        onUpdateAppearance(AppearanceStore.load(appContext))
                        scope.launch { afterDataChanged(appContext) }
                    },
                    onShowToast = onShowToast,
                    onDismiss = { showBackup = false },
                )
            }

            if (showExams) {
                ExamsSheet(
                    schedule = schedule,
                    now = now,
                    checkedAt = currentSaved.savedAt,
                    onRefresh = {
                        showExams = false
                        loginError = null
                        showLogin = true
                    },
                    onDismiss = { showExams = false },
                )
            }

            agendaSheet?.let { (item, course) ->
                AgendaSheet(
                    schedule = schedule,
                    now = now.toLocalDateTime(),
                    editing = item,
                    prefillCourse = course,
                    onChanged = { agendaChanged() },
                    onShowToast = onShowToast,
                    onDismiss = { agendaSheet = null },
                )
            }

            shareScope?.let { s ->
                ShareSheet(
                    schedule = schedule,
                    agenda = agenda,
                    now = now,
                    initialScope = s,
                    onShowToast = onShowToast,
                    onDismiss = { shareScope = null },
                )
            }

            if (showCompare) {
                CompareSheet(
                    schedule = schedule,
                    now = schoolNow,
                    onShareMine = {
                        showCompare = false
                        shareScope = 2
                    },
                    onShowToast = onShowToast,
                    onDismiss = { showCompare = false },
                )
            }

            // 上课通知提醒设置底部弹层
            if (showReminderSheet) {
                ReminderSettingsSheet(
                    settings = reminderSettings,
                    onUpdateSettings = { updated ->
                        reminderSettings = updated
                        ClassReminders.saveSettings(appContext, updated)
                    },
                    onShowToast = onShowToast,
                    onDismiss = { showReminderSheet = false },
                )
            }

            if (showHolidaySheet && schedule.isUsst) {
                HolidaySheet(
                    schedule = schedule,
                    today = schoolNow.toLocalDate(),
                    onChanged = {
                        saved = ScheduleStore.read(appContext)
                        scope.launch { afterDataChanged(appContext) }
                    },
                    onShowToast = onShowToast,
                    onDismiss = { showHolidaySheet = false },
                )
            }

            if (showCalendarSheet) {
                CalendarExportSheet(onShowToast = onShowToast, onDismiss = { showCalendarSheet = false })
            }

            keepAliveSheet?.let { fromHint ->
                KeepAliveSheet(
                    resumeCount = resumeCount,
                    fromHint = fromHint,
                    onShowToast = onShowToast,
                    onDismiss = { keepAliveSheet = null },
                )
            }

            scheduleChanges?.let { changes ->
                ScheduleChangesSheet(changes = changes, onDismiss = { scheduleChanges = null })
            }
        }

        // 别人分享过来的课表链接（没登录也能看）
        importPayload?.let { payload ->
            ImportShareSheet(
                payload = payload,
                onImported = {
                    importPayload = null
                    if (saved != null) showCompare = true else onShowToast("登录后就能在「和同学对比空闲」里对比")
                },
                onShowToast = onShowToast,
                onDismiss = { importPayload = null },
            )
        }

        // 多校测试版：「我的」里打开的诊断页
        if (showDiagnostics) {
            DiagnosticsScreen(
                school = SchoolPrefs.schoolOfUsername(saved?.username)?.let { s -> if (s.custom) SchoolPrefs.selected(appContext) else s }
                    ?: SchoolPrefs.selected(appContext),
                onBack = { showDiagnostics = false },
                onShowToast = onShowToast,
            )
        }

        // 弹簧玻璃退出确认弹窗
        if (showLogoutConfirm) {
            SpringConfirmDialog(
                title = "退出登录？",
                body = "退出后会删除这台设备上记住的密码、课表、「不得翘课」标记、自己的日程和作业、导入的同学课表，以及同步到系统日历的课程，并停止课前通知提醒。",
                confirmText = "退出登录",
                isDestructive = true,
                onConfirm = {
                    showLogoutConfirm = false
                    LoginCredentials.forget(appContext)
                    ScheduleStore.clear(appContext)
                    if (BuildConfig.MULTI_SCHOOL) {
                        SchoolPrefs.clearWebSession()
                        Diagnostics.info(appContext, "退出登录", "已删除本机课表")
                    }
                    WidgetUpdater.updateAll(appContext)
                    ClassReminders.cancel(appContext, includeSnooze = true)
                    ClassSession.stop(appContext)
                    Agenda.clear(appContext)
                    Friends.clear(appContext)
                    GradesStore.clear(appContext)
                    agenda = emptyList()
                    MustAlarm.dismiss(appContext)
                    scope.launch(Dispatchers.IO) { runCatching { CalendarExport.removeFromSystem(appContext) } }
                    saved = null
                    detailSelection = null
                    courseDraft = null
                    undoAction = null
                    showMe = false
                    showReminderSheet = false
                    chosenWeek = null
                    scope.launch { pagerState.scrollToPage(0) }
                    showLogin = true
                },
                onDismiss = { showLogoutConfirm = false },
            )
        }
    }
}

/** 底部“已添加 · 撤销”提示 */
private data class UndoAction(
    val message: String,
    val undo: (() -> Unit)?,
    val id: Long = System.nanoTime(),
)

@Composable
private fun UndoSnackbar(action: UndoAction?, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalKbColors.current
    val last = remember { mutableStateOf<UndoAction?>(null) }
    SideEffect { if (action != null) last.value = action }
    LaunchedEffect(action?.id) {
        if (action != null) {
            delay(4500)
            onDone()
        }
    }
    AnimatedVisibility(
        visible = action != null,
        enter = slideInVertically(spring(dampingRatio = 0.72f, stiffness = 520f)) { it / 2 } + fadeIn(tween(160)),
        exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(160)),
        modifier = modifier,
    ) {
        val a = action ?: last.value ?: return@AnimatedVisibility
        Row(
            modifier = Modifier
                .padding(horizontal = 18.dp)
                .fillMaxWidth()
                .shadow(16.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(colors.text)
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(a.message, fontSize = 13.5.sp, color = colors.surface, maxLines = 2, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
            val undo = a.undo
            if (undo != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .bouncyClick(pressedScale = 0.92f) {
                            undo()
                            onDone()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text("撤销", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (colors.dark) Color(0xFF2556D8) else Color(0xFF8EB3FF))
                }
            }
        }
    }
}
