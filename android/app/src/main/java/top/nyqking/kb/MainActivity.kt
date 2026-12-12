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
import androidx.compose.runtime.mutableStateOf
import top.nyqking.kb.ui.KbApp
import top.nyqking.kb.ui.KbTheme
import top.nyqking.kb.ui.MainTab

class MainActivity : ComponentActivity() {
    private lateinit var updates: AppUpdates
    private val requestedTab = mutableStateOf<MainTab?>(null)
    private val requestedShare = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        updates = AppUpdates(this, savedInstanceState)
        applyLaunchIntent(intent)
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { ScheduleStore.read(this@MainActivity) }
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
        WidgetHealth.checkAndHint(this)
        lifecycleScope.launch(Dispatchers.IO) {
            WidgetUpdater.updateAll(applicationContext)
            ClassReminders.reschedule(applicationContext)
            ClassSession.sync(applicationContext)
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
