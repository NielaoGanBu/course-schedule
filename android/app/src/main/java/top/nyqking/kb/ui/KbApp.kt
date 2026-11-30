package top.nyqking.kb.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import android.content.Context
import top.nyqking.kb.Agenda
import top.nyqking.kb.AgendaItem
import top.nyqking.kb.AppearanceSettings
import top.nyqking.kb.AppearanceStore
import top.nyqking.kb.BuildConfig
import top.nyqking.kb.Friends
import top.nyqking.kb.GradesStore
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
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class MainTab { TODAY, WEEK }

/** 课表、标记或校历变了以后：小组件、课前提醒、上课状态、系统日历全部跟上 */
private suspend fun afterDataChanged(app: Context) {
    WidgetUpdater.updateAll(app)
    ClassReminders.reschedule(app)
    ClassSession.sync(app)
    withContext(Dispatchers.IO) { CalendarExport.resyncIfEnabled(app) }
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
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val colors = LocalKbColors.current
    val scope = rememberCoroutineScope()

    var saved by remember { mutableStateOf(initialSaved) }
    var showLogin by rememberSaveable { mutableStateOf(initialSaved == null) }
    var chosenWeek by rememberSaveable { mutableStateOf<Int?>(null) }
    var detailSelection by remember { mutableStateOf<Pair<Schedule.Course, Int>?>(null) }
    var showReminderSheet by remember { mutableStateOf(false) }
    var reminderSettings by remember { mutableStateOf(ClassReminders.readSettings(appContext)) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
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
    var customCourseEdit by remember { mutableStateOf<Pair<Boolean, Schedule.Course?>>(false to null) }
    var overrideSelection by remember { mutableStateOf<Pair<Schedule.Course, Int>?>(null) }
    var showGrades by remember { mutableStateOf(false) }
    var showFreeRooms by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }

    LaunchedEffect(requestedShare) {
        if (requestedShare != null) {
            importPayload = requestedShare
            onConsumeShare()
        }
    }

    fun agendaChanged() {
        agenda = Agenda.load(appContext)
        scope.launch { afterDataChanged(appContext) }
    }

    // 校历（放假 / 调休）每 12 小时最多联网更新一次，有变化就重读课表
    LaunchedEffect(Unit) {
        val changed = withContext(Dispatchers.IO) { runCatching { SchoolCalendar.refresh(appContext) }.getOrDefault(false) }
        if (changed) {
            saved = withContext(Dispatchers.IO) { ScheduleStore.read(appContext) }
            afterDataChanged(appContext)
        }
    }

    var loginLoading by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }

    val pagerState = rememberPagerState(
        initialPage = if (requestedTab == MainTab.WEEK) 1 else 0,
        pageCount = { 2 },
    )

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            val target = if (requestedTab == MainTab.WEEK) 1 else 0
            pagerState.animateScrollToPage(
                page = target,
                animationSpec = spring(dampingRatio = 0.76f, stiffness = 360f),
            )
            detailSelection = null
            onConsumeRequestedTab()
        }
    }

    // 每分钟准点刷新当前时间，仅局部重组倒计时与节次尺，不重置滚动位置
    var now by remember { mutableStateOf(LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)) }
    LaunchedEffect(Unit) {
        while (true) {
            val waitMs = 60_000L - (System.currentTimeMillis() % 60_000L) + 150L
            delay(waitMs)
            now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        }
    }

    // 返回键：先关弹层，再从“更新课表”返回课表
    BackHandler(
        enabled = showBackup || showAppearance || showFreeRooms || showGrades || overrideSelection != null || customCourseEdit.first ||
            showExams || agendaSheet != null || shareScope != null || showCompare || importPayload != null ||
            showReminderSheet || showCalendarSheet || showHolidaySheet || scheduleChanges != null || detailSelection != null || (showLogin && saved != null),
    ) {
        when {
            showBackup -> showBackup = false
            showAppearance -> showAppearance = false
            showFreeRooms -> showFreeRooms = false
            showGrades -> showGrades = false
            overrideSelection != null -> overrideSelection = null
            customCourseEdit.first -> customCourseEdit = false to null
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
            showLogin && saved != null -> {
                showLogin = false
                loginError = null
            }
        }
    }

    fun performFetch(username: String, request: () -> JSONObject) {
        if (loginLoading) return
        scope.launch {
            loginLoading = true
            loginError = null
            try {
                val previous = saved
                val data = withContext(Dispatchers.IO) { request() }
                val updated = withContext(Dispatchers.IO) { ScheduleStore.save(appContext, data, username) }
                saved = updated
                chosenWeek = null
                showLogin = false
                // 同一个账号重新读取：告诉用户哪里变了
                if (previous != null && previous.username == username) {
                    val diff = ScheduleDiff.compute(previous.schedule, updated.schedule)
                    if (diff.isEmpty()) onShowToast("课表已更新，和上次相比没有变化") else scheduleChanges = diff
                }
                afterDataChanged(appContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ScheduleApi.Rejected) {
                loginError = e.message.orEmpty().ifBlank { "登录被拒绝，请检查学号和密码。" }
            } catch (_: Exception) {
                loginError = "暂时无法读取课表，请检查网络后重试。"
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
        if (showLogin || currentSaved == null) {
            LoginScreen(
                initialUsername = currentSaved?.username.orEmpty(),
                isRefreshing = currentSaved != null,
                lastSavedAt = currentSaved?.savedAt,
                loading = loginLoading,
                errorMessage = loginError,
                onSubmit = { u, p -> performFetch(u) { ScheduleApi.login(u, p) } },
                onCancelRefresh = if (currentSaved != null) {
                    { showLogin = false; loginError = null }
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
            val activeWeek = (chosenWeek ?: schedule.currentDisplayWeek(now.toLocalDate()))
                .coerceIn(1, schedule.maxWeek)

            // 全屏左右滑动切页 + 微微景深缩放，与底部液态玻璃果冻水滴 1:1 实时联动
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageOffset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                    .coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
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
                            onOpenCourse = { c, w -> detailSelection = c to w },
                            onRefresh = { loginError = null; showLogin = true },
                            onCheckUpdate = onCheckUpdate,
                            onOpenCalendarExport = { showCalendarSheet = true },
                            onOpenHolidays = { showHolidaySheet = true },
                            agenda = agenda,
                            onOpenExams = { showExams = true },
                            onOpenAgenda = { item -> agendaSheet = item to null },
                            onToggleDone = { item ->
                                runCatching { Agenda.setDone(appContext, item.id, !item.done) }
                                agendaChanged()
                            },
                            onOpenShare = { shareScope = 0 },
                            onOpenCompare = { showCompare = true },
                            onOpenAddCourse = { customCourseEdit = true to null },
                            onOpenGrades = { showGrades = true },
                            onOpenFreeRooms = { showFreeRooms = true },
                            onOpenAppearance = { showAppearance = true },
                            onOpenBackup = { showBackup = true },
                            onShowToast = onShowToast,
                            onLogout = { showLogoutConfirm = true },
                            onLoadDemo = if (BuildConfig.DEBUG) {
                                { performFetch("") { ScheduleApi.demo() } }
                            } else {
                                null
                            },
                        )
                    } else {
                        WeekScreen(
                            saved = currentSaved,
                            week = activeWeek,
                            now = now,
                            onChangeWeek = { chosenWeek = it },
                            onOpenCourse = { c, w -> detailSelection = c to w },
                            agenda = agenda,
                        )
                    }
                }
            }

            // 底部液态玻璃 + 果冻滑动切换条：点按、拖拽 Dock、或直接左右滑屏都能实时丝滑联动
            val pagerProgress = pagerState.currentPage + pagerState.currentPageOffsetFraction
            LiquidGlassDock(
                selectedIndex = pagerState.currentPage,
                labels = listOf("今天", "周课表"),
                externalProgress = pagerProgress,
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
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            )

            // 课程详情底部弹层
            detailSelection?.let { (course, week) ->
                CourseDetailSheet(
                    schedule = schedule,
                    course = course,
                    week = week,
                    now = now,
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
                            customCourseEdit = true to course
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

            if (customCourseEdit.first) {
                CustomCourseSheet(
                    existing = customCourseEdit.second,
                    maxWeek = schedule.maxWeek,
                    onSave = { custom ->
                        val updated = runCatching { ScheduleStore.upsertCustomCourse(appContext, custom) }.getOrNull()
                        if (updated != null) {
                            saved = updated
                            customCourseEdit = false to null
                            scope.launch { afterDataChanged(appContext) }
                            onShowToast("已保存自定义课程")
                        }
                    },
                    onDelete = { id ->
                        val updated = runCatching { ScheduleStore.deleteCustomCourse(appContext, id) }.getOrNull()
                        if (updated != null) {
                            saved = updated
                            customCourseEdit = false to null
                            scope.launch { afterDataChanged(appContext) }
                            onShowToast("已删除自定义课程")
                        }
                    },
                    onDismiss = { customCourseEdit = false to null },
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
                    today = now.toLocalDate(),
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
                ExamsSheet(schedule = schedule, now = now, onDismiss = { showExams = false })
            }

            agendaSheet?.let { (item, course) ->
                AgendaSheet(
                    schedule = schedule,
                    now = now,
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
                    now = now,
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

            if (showHolidaySheet) {
                HolidaySheet(
                    schedule = schedule,
                    today = now.toLocalDate(),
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

        // 弹簧玻璃退出确认弹窗
        if (showLogoutConfirm) {
            SpringConfirmDialog(
                title = "退出登录？",
                body = "退出后会删除这台设备上的课表、「不得翘课」标记、自己的日程和作业、导入的同学课表，以及同步到系统日历的课程，并停止课前通知提醒。",
                confirmText = "退出登录",
                isDestructive = true,
                onConfirm = {
                    showLogoutConfirm = false
                    ScheduleStore.clear(appContext)
                    WidgetUpdater.updateAll(appContext)
                    ClassReminders.cancel(appContext)
                    ClassSession.stop(appContext)
                    Agenda.clear(appContext)
                    Friends.clear(appContext)
                    GradesStore.clear(appContext)
                    agenda = emptyList()
                    MustAlarm.dismiss(appContext)
                    scope.launch(Dispatchers.IO) { runCatching { CalendarExport.removeFromSystem(appContext) } }
                    saved = null
                    detailSelection = null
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
