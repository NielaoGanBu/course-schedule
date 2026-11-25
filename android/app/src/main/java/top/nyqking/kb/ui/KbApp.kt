package top.nyqking.kb.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.nyqking.kb.BuildConfig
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
    var showLogoutConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            selectedTab = requestedTab
            detailSelection = null
            onConsumeRequestedTab()
        }
    }

    var loginLoading by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }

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
    BackHandler(enabled = detailSelection != null || (showLogin && saved != null)) {
        when {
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

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "mainTab",
            ) { tab ->
                when (tab) {
                    MainTab.TODAY -> TodayScreen(
                        saved = currentSaved,
                        now = now,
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

            // 方案 A 底部悬浮胶囊 Dock（取代 1.4 顶栏双层笨重按钮）
            FloatingBottomDock(
                selected = selectedTab,
                onSelect = { selectedTab = it },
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
                    onSaveMark = { mark ->
                        val updated = runCatching {
                            ScheduleStore.mark(appContext, course, week, mark)
                        }.getOrNull()
                        if (updated == null) {
                            onShowToast("没能保存标记，请重试。")
                        } else {
                            saved = updated
                            WidgetUpdater.updateAll(appContext)
                        }
                    },
                    onDismiss = { detailSelection = null },
                )
            }
        }

        if (showLogoutConfirm) {
            AlertDialog(
                onDismissRequest = { showLogoutConfirm = false },
                containerColor = colors.surface,
                titleContentColor = colors.text,
                textContentColor = colors.muted,
                title = { Text("退出登录？", fontWeight = FontWeight.Bold) },
                text = { Text("退出后会删除这台设备上的课表和「不得翘课」标记。") },
                dismissButton = {
                    TextButton(onClick = { showLogoutConfirm = false }) {
                        Text("取消", color = colors.muted)
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLogoutConfirm = false
                            ScheduleStore.clear(appContext)
                            WidgetUpdater.updateAll(appContext)
                            saved = null
                            detailSelection = null
                            chosenWeek = null
                            selectedTab = MainTab.TODAY
                            showLogin = true
                        },
                    ) {
                        Text("退出", color = colors.must, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
        }
    }
}

@Composable
private fun FloatingBottomDock(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalKbColors.current
    val shape = RoundedCornerShape(999.dp)

    Row(
        modifier = modifier
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (colors.dark) 0.6f else 0.18f),
                spotColor = Color.Black.copy(alpha = if (colors.dark) 0.6f else 0.18f),
            )
            .clip(shape)
            .background(colors.dockBg)
            .border(1.dp, colors.dockBorder, shape)
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DockTabItem(
            label = "今天",
            selected = selected == MainTab.TODAY,
            onClick = { onSelect(MainTab.TODAY) },
        )
        DockTabItem(
            label = "周课表",
            selected = selected == MainTab.WEEK,
            onClick = { onSelect(MainTab.WEEK) },
        )
    }
}

@Composable
private fun DockTabItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalKbColors.current
    val bg by animateColorAsState(
        targetValue = if (selected) colors.dockActiveBg else Color.Transparent,
        animationSpec = tween(220),
        label = "dockBg",
    )
    val ink by animateColorAsState(
        targetValue = if (selected) colors.dockActiveInk else colors.muted,
        animationSpec = tween(220),
        label = "dockInk",
    )
    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 26.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
        )
    }
}
