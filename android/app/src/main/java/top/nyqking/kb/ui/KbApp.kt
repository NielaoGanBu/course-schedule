package top.nyqking.kb.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.nyqking.kb.BuildConfig
import top.nyqking.kb.ClassReminders
import top.nyqking.kb.Schedule
import top.nyqking.kb.ScheduleApi
import top.nyqking.kb.ScheduleStore
import top.nyqking.kb.WidgetUpdater
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

enum class MainTab { TODAY, WEEK }

@Composable
fun KbApp(
    initialSaved: ScheduleStore.Saved?,
    requestedTab: MainTab? = null,
    onConsumeRequestedTab: () -> Unit = {},
    onCheckUpdate: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val colors = LocalKbColors.current
    val scope = rememberCoroutineScope()

    var saved by remember { mutableStateOf(initialSaved) }
    var showLogin by rememberSaveable { mutableStateOf(initialSaved == null) }
    var selectedTab by rememberSaveable { mutableStateOf(requestedTab ?: MainTab.TODAY) }
    var chosenWeek by rememberSaveable { mutableStateOf<Int?>(null) }
    var detailSelection by remember { mutableStateOf<Pair<Schedule.Course, Int>?>(null) }
    var showReminderSheet by remember { mutableStateOf(false) }
    var reminderSettings by remember { mutableStateOf(ClassReminders.readSettings(appContext)) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    var loginLoading by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            selectedTab = requestedTab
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
    BackHandler(enabled = showReminderSheet || detailSelection != null || (showLogin && saved != null)) {
        when {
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
                val data = withContext(Dispatchers.IO) { request() }
                val updated = withContext(Dispatchers.IO) { ScheduleStore.save(appContext, data, username) }
                saved = updated
                chosenWeek = null
                showLogin = false
                WidgetUpdater.updateAll(appContext)
                ClassReminders.reschedule(appContext)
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

            // 方向感同步切换动效（与底部液态玻璃果冻滑块方向一致）
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val toWeek = targetState == MainTab.WEEK
                    (slideInHorizontally(spring(dampingRatio = 0.80f, stiffness = 380f)) { if (toWeek) it / 7 else -it / 7 } +
                        fadeIn(tween(210)) +
                        scaleIn(initialScale = 0.985f, animationSpec = tween(220))) togetherWith
                        (slideOutHorizontally(tween(170)) { if (toWeek) -it / 9 else it / 9 } +
                            fadeOut(tween(150)) +
                            scaleOut(targetScale = 0.985f, animationSpec = tween(160)))
                },
                label = "mainTab",
            ) { tab ->
                when (tab) {
                    MainTab.TODAY -> TodayScreen(
                        saved = currentSaved,
                        now = now,
                        remindersEnabled = reminderSettings.enabled && ClassReminders.hasNotificationPermission(appContext),
                        onOpenReminders = { showReminderSheet = true },
                        onOpenCourse = { c, w -> detailSelection = c to w },
                        onRefresh = { loginError = null; showLogin = true },
                        onCheckUpdate = onCheckUpdate,
                        onLogout = { showLogoutConfirm = true },
                        onLoadDemo = if (BuildConfig.DEBUG) {
                            { performFetch("") { ScheduleApi.demo() } }
                        } else {
                            null
                        },
                    )

                    MainTab.WEEK -> WeekScreen(
                        saved = currentSaved,
                        week = activeWeek,
                        now = now,
                        onChangeWeek = { chosenWeek = it },
                        onOpenCourse = { c, w -> detailSelection = c to w },
                    )
                }
            }

            // 底部液态玻璃 + 果冻滑动切换条（支持点击与直接横向拖拽）
            LiquidGlassDock(
                selectedIndex = if (selectedTab == MainTab.TODAY) 0 else 1,
                labels = listOf("今天", "周课表"),
                onSelect = { idx ->
                    selectedTab = if (idx == 0) MainTab.TODAY else MainTab.WEEK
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
                            WidgetUpdater.updateAll(appContext)
                            ClassReminders.reschedule(appContext)
                        }
                    },
                    onDismiss = { detailSelection = null },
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
        }

        // 弹簧玻璃退出确认弹窗
        if (showLogoutConfirm) {
            SpringConfirmDialog(
                title = "退出登录？",
                body = "退出后会删除这台设备上的课表、「不得翘课」标记，并停止课前通知提醒。",
                confirmText = "退出登录",
                isDestructive = true,
                onConfirm = {
                    showLogoutConfirm = false
                    ScheduleStore.clear(appContext)
                    WidgetUpdater.updateAll(appContext)
                    ClassReminders.cancel(appContext)
                    saved = null
                    detailSelection = null
                    showReminderSheet = false
                    chosenWeek = null
                    selectedTab = MainTab.TODAY
                    showLogin = true
                },
                onDismiss = { showLogoutConfirm = false },
            )
        }
    }
}
