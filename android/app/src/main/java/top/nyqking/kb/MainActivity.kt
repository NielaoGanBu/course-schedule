package top.nyqking.kb

import android.content.Intent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import top.nyqking.kb.ui.KbApp
import top.nyqking.kb.ui.KbTheme
import top.nyqking.kb.ui.MainTab

class MainActivity : ComponentActivity() {
    private lateinit var updates: AppUpdates
    private val requestedTab = mutableStateOf<MainTab?>(null)
    private val requestedShare = mutableStateOf<String?>(null)
    /** 每次回到前台加一，界面据此重读小组件上勾掉的待办等外部改动 */
    private val resumeCount = mutableIntStateOf(0)
    /** 小组件上次没能按时刷新，回到前台时请界面弹出“后台运行”面板 */
    private val keepAliveHint = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        updates = AppUpdates(this, savedInstanceState)
        applyLaunchIntent(intent)
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                if (BuildConfig.MULTI_SCHOOL) {
                    assets.open("schools.json").bufferedReader().use { top.nyqking.kb.school.Schools.initialize(it.readText()) }
                }
                ScheduleStore.read(this@MainActivity)
            }
            showContent(saved)
        }
    }

    private fun showContent(initialSaved: ScheduleStore.Saved?) {
        val appearanceState = mutableStateOf(AppearanceStore.load(this))

        setContent {
            KbTheme(appearance = appearanceState.value) {
                KbApp(
                    initialSaved = initialSaved,
                    appearance = appearanceState.value,
                    onUpdateAppearance = { updated ->
                        appearanceState.value = AppearanceStore.save(applicationContext, updated)
                    },
                    requestedTab = requestedTab.value,
                    onConsumeRequestedTab = { requestedTab.value = null },
                    requestedShare = requestedShare.value,
                    onConsumeShare = { requestedShare.value = null },
                    onCheckUpdate = { updates.check(manual = true) },
                    onShowToast = { msg -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show() },
                    resumeCount = resumeCount.intValue,
                    keepAliveHint = keepAliveHint.value,
                    onConsumeKeepAliveHint = { keepAliveHint.value = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyLaunchIntent(intent)
    }

    private fun applyLaunchIntent(intent: Intent?) {
        // 同学分享的课表链接：https://kb.nyqking.top/s/#… 或 usstkb://share#…
        ShareCodec.payloadOf(intent?.data)?.let { requestedShare.value = it }
        if (intent?.hasExtra(WidgetUpdater.EXTRA_OPEN_WEEK) == true) {
            requestedTab.value = if (intent.getBooleanExtra(WidgetUpdater.EXTRA_OPEN_WEEK, false)) {
                MainTab.WEEK
            } else {
                MainTab.TODAY
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (WidgetHealth.shouldHint(this)) keepAliveHint.value = true
        resumeCount.intValue++
        lifecycleScope.launch(Dispatchers.IO) {
            KeepAlive.onAppStart(applicationContext)
            WidgetUpdater.updateAll(applicationContext)
            ClassReminders.reschedule(applicationContext)
            ClassSession.sync(applicationContext)
            CalendarExport.migrateTimeZone(applicationContext)
        }
        updates.checkOnLaunch()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        updates.saveState(outState)
    }

    override fun onDestroy() {
        updates.close()
        super.onDestroy()
    }
}
