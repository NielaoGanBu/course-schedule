package top.nyqking.kb

import android.app.AlertDialog
import android.content.res.Configuration
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class MainActivity : ComponentActivity() {
    private enum class Page { LOGIN, SCHEDULE, DETAIL }

    private lateinit var root: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var body: FrameLayout
    private lateinit var updates: AppUpdates
    private lateinit var screens: ScheduleScreens
    private var saved: ScheduleStore.Saved? = null
    private var page = Page.LOGIN
    private var showWeek = false
    private var chosenWeek: Int? = null
    private var selection: Pair<Schedule.Course, Int>? = null
    private var scroll: ScrollView? = null
    private var gridScroll: HorizontalScrollView? = null
    private var todayY = 0
    private var weekY = 0
    private var weekX = 0
    private var loginName: EditText? = null
    private var pending: Job? = null
    private var minuteShown: LocalDateTime? = null

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = returnToSchedule()
    }
    private val tick = object : Runnable {
        override fun run() {
            val minute = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
            if (page == Page.SCHEDULE && minuteShown != minute) {
                rememberScheduleScroll()
                renderSchedule()
            }
            root.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val ground = getColor(R.color.app_background)
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val bars = if (night) SystemBarStyle.dark(ground) else SystemBarStyle.light(ground, ground)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        super.onCreate(savedInstanceState)
        updates = AppUpdates(this, savedInstanceState)
        screens = ScheduleScreens(this, ::openCourse)
        saved = ScheduleStore.read(this)
        showWeek = savedInstanceState?.getBoolean("show_week") ?: false
        chosenWeek = savedInstanceState?.getInt("chosen_week")?.takeIf { it > 0 }
        todayY = savedInstanceState?.getInt("today_y") ?: 0
        weekY = savedInstanceState?.getInt("week_y") ?: 0
        weekX = savedInstanceState?.getInt("week_x") ?: 0
        val detailIndex = savedInstanceState?.getInt("detail_index", -1) ?: -1
        val detailWeek = savedInstanceState?.getInt("detail_week", 1) ?: 1
        selection = saved?.schedule?.courses?.getOrNull(detailIndex)?.let { it to detailWeek }
        page = when {
            saved == null || savedInstanceState?.getBoolean("login") == true -> Page.LOGIN
            selection != null -> Page.DETAIL
            else -> Page.SCHEDULE
        }

        root = column().apply { setBackgroundColor(ground) }
        header = column()
        body = FrameLayout(this)
        root.append(header)
        root.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val available = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(available.left, available.top, available.right, available.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
        onBackPressedDispatcher.addCallback(this, back)
        render(savedInstanceState?.getString("login_name"))
    }

    override fun onStart() {
        super.onStart()
        tick.run()
    }

    override fun onResume() {
        super.onResume()
        WidgetHealth.checkAndHint(this)
        WidgetUpdater.updateAll(applicationContext)
        updates.checkOnLaunch()
    }

    override fun onStop() {
        root.removeCallbacks(tick)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        rememberScheduleScroll()
        outState.putBoolean("show_week", showWeek)
        outState.putInt("chosen_week", chosenWeek ?: 0)
        outState.putInt("today_y", todayY)
        outState.putInt("week_y", weekY)
        outState.putInt("week_x", weekX)
        outState.putBoolean("login", page == Page.LOGIN)
        outState.putString("login_name", loginName?.text?.toString())
        selection?.let { (course, week) ->
            outState.putInt("detail_index", saved?.schedule?.courses?.indexOf(course) ?: -1)
            outState.putInt("detail_week", week)
        }
        updates.saveState(outState)
    }

    override fun onDestroy() {
        updates.close()
        super.onDestroy()
    }

    private fun render(loginUsername: String? = null) {
        back.isEnabled = page == Page.DETAIL || (page == Page.LOGIN && saved != null)
        if (page != Page.LOGIN) loginName = null
        renderHeader()
        when (page) {
            Page.LOGIN -> renderLogin(loginUsername ?: saved?.username.orEmpty())
            Page.SCHEDULE -> renderSchedule()
            Page.DETAIL -> renderDetail()
        }
    }

    private fun renderHeader() {
        header.removeAllViews()
        val bar = row().apply {
            minimumHeight = dp(56)
            setPadding(dp(10), 0, dp(10), 0)
            if (back.isEnabled) addView(iconButton(R.drawable.ic_app_back, "返回课表", ::returnToSchedule))
            val title = if (page == Page.DETAIL) "课程详情" else getString(R.string.app_name)
            val heading = label(title, 20, medium = true).apply { setPadding(dp(10), 0, dp(8), 0) }
            addView(heading, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (page != Page.DETAIL) {
                val menu = iconButton(R.drawable.ic_app_more, "更多选项") { }
                menu.setOnClickListener { showMenu(menu) }
                addView(menu)
            }
        }
        header.append(bar)
        if (page == Page.SCHEDULE) {
            val tabs = row().apply {
                val gutter = ((resources.configuration.screenWidthDp - 820) / 2).coerceAtLeast(18)
                setPadding(dp(gutter), 0, dp(gutter), dp(6))
                for ((index, name) in listOf("今天", "周课表").withIndex()) {
                    val selected = (index == 1) == showWeek
                    val tone = if (selected) ButtonTone.TONAL else ButtonTone.TEXT
                    addView(action(name, tone) { selectWeek(index == 1) }.apply {
                        isSelected = selected
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (index > 0) marginStart = dp(8) })
                }
            }
            header.append(tabs)
        }
        header.divider()
    }

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        fun item(title: String, run: () -> Unit) {
            menu.menu.add(title).setOnMenuItemClickListener { run(); true }
        }
        if (page == Page.SCHEDULE) item("更新课表") {
            rememberScheduleScroll()
            page = Page.LOGIN
            render()
        }
        item(getString(R.string.update_check)) { updates.check(manual = true) }
        if (page == Page.SCHEDULE) item("退出登录", ::confirmLogout)
        if (BuildConfig.DEBUG && page == Page.LOGIN) item("加载演示课表") {
            fetchSchedule("", { ScheduleApi.demo() }, {}, ::showError)
        }
        menu.show()
    }

    private fun renderLogin(username: String) {
        val refresh = saved != null
        val form = pageColumn(maxWidth = 450)
        form.section(if (refresh) "更新课表" else "登录课表", 20, 30)
        form.append(label("上海理工大学统一身份认证", 15, R.color.app_muted), 8)
        saved?.savedAt?.atZone(ZoneId.systemDefault())?.let { date ->
            form.append(label("上次更新于 ${date.toLocalDate().displayDate()} ${date.toLocalTime().displayTime()}", 13, R.color.app_muted), 6)
        }
        val account = field("学号", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 32).apply {
            setText(username)
            setAutofillHints(View.AUTOFILL_HINT_USERNAME)
            imeOptions = EditorInfo.IME_ACTION_NEXT
        }
        loginName = account
        val password = field("密码", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 128).apply {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSaveEnabled = false
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        account.nextFocusForwardId = password.id
        addField(form, "学号", account, 24)
        addField(form, "密码", password, 14)

        val error = label("", 13, R.color.app_error).apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        form.append(error, 10)
        val submitText = if (refresh) "登录并更新" else "登录并读取课表"
        val submit = action(submitText, ButtonTone.FILLED) { password.onEditorAction(EditorInfo.IME_ACTION_DONE) }
        password.setOnEditorActionListener { _, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            val enteredName = account.text.toString().trim()
            val enteredPassword = password.text.toString()
            when {
                enteredName.isBlank() -> { account.error = "请填写学号"; account.requestFocus() }
                enteredPassword.isEmpty() -> { password.error = "请填写密码"; password.requestFocus() }
                else -> {
                    WindowInsetsControllerCompat(window, root).hide(WindowInsetsCompat.Type.ime())
                    error.visibility = View.GONE
                    fetchSchedule(enteredName, { ScheduleApi.login(enteredName, enteredPassword) }, { loading ->
                        submit.isEnabled = !loading
                        submit.alpha = if (loading) .65f else 1f
                        submit.text = if (loading) "正在登录学校系统…" else submitText
                        account.isEnabled = !loading
                        password.isEnabled = !loading
                    }) { message ->
                        error.text = message
                        error.visibility = View.VISIBLE
                    }
                }
            }
            true
        }
        form.append(submit, 16)
        form.append(label("密码只用于这次登录，App 和服务器均不保存。", 13, R.color.app_muted), 12)
        if (refresh) form.append(action("返回课表", onClick = ::returnToSchedule), 8)
        val scrollView = scroller(form).apply {
            isFocusableInTouchMode = true
        }
        showContent(scrollView)
        scrollView.requestFocus()
    }

    private fun field(description: String, type: Int, limit: Int) = EditText(this).apply {
        id = View.generateViewId()
        hint = description
        textSize = 16f
        setSingleLine(true)
        inputType = type
        minimumHeight = dp(52)
        filters = arrayOf(InputFilter.LengthFilter(limit))
        setTextColor(getColor(R.color.app_text))
        setHintTextColor(getColor(R.color.app_muted))
        setPadding(dp(14), dp(8), dp(14), dp(8))
    }

    private fun addField(form: LinearLayout, name: String, input: EditText, space: Int) {
        form.append(label(name, 14, medium = true).apply { labelFor = input.id }, space)
        form.append(input, 3)
    }

    private fun fetchSchedule(username: String, request: () -> JSONObject, loading: (Boolean) -> Unit, failure: (String) -> Unit) {
        if (pending?.isActive == true) return
        pending = lifecycleScope.launch {
            loading(true)
            try {
                val data = withContext(Dispatchers.IO) { request() }
                saved = ScheduleStore.save(applicationContext, data, username)
                chosenWeek = null
                todayY = 0
                weekY = 0
                weekX = 0
                page = Page.SCHEDULE
                WidgetUpdater.updateAll(applicationContext)
                render()
            } catch (error: CancellationException) {
                throw error
            } catch (error: ScheduleApi.Rejected) {
                failure(error.message.orEmpty())
            } catch (_: Exception) {
                failure("暂时无法读取课表，请检查网络后重试。")
            } finally {
                loading(false)
            }
        }
    }

    private fun selectWeek(weekTab: Boolean) {
        if (showWeek == weekTab) return
        rememberScheduleScroll()
        showWeek = weekTab
        renderHeader()
        renderSchedule()
    }

    private fun renderSchedule() {
        val entry = checkNotNull(saved)
        val schedule = entry.schedule
        val now = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        minuteShown = now
        val content = if (showWeek) {
            val week = (chosenWeek ?: schedule.currentDisplayWeek(now.toLocalDate())).coerceIn(1, schedule.maxWeek)
            val (column, horizontal) = screens.week(schedule, week, now) { selected ->
                if (week != selected) {
                    chosenWeek = selected
                    rememberScheduleScroll()
                    weekY = 0
                    renderSchedule()
                }
            }
            gridScroll = horizontal
            horizontal.post { horizontal.scrollTo(weekX, 0) }
            column
        } else {
            gridScroll = null
            screens.today(schedule, now)
        }
        entry.savedAt?.atZone(ZoneId.systemDefault())?.let { date ->
            content.append(label("更新于 ${date.toLocalDate().displayDate()} ${date.toLocalTime().displayTime()}", 12, R.color.app_muted), 18)
        }
        val requestedY = if (showWeek) weekY else todayY
        val screen = scroller(content)
        showContent(screen)
        if (requestedY > 0) screen.post { screen.scrollTo(0, requestedY) }
    }

    private fun rememberScheduleScroll() {
        if (page != Page.SCHEDULE) return
        if (showWeek) {
            weekY = scroll?.scrollY ?: 0
            weekX = gridScroll?.scrollX ?: 0
        } else todayY = scroll?.scrollY ?: 0
    }

    private fun openCourse(course: Schedule.Course, week: Int) {
        rememberScheduleScroll()
        selection = course to week
        page = Page.DETAIL
        render()
    }

    private fun renderDetail(restoreY: Int = 0) {
        val schedule = checkNotNull(saved).schedule
        val (course, week) = checkNotNull(selection)
        val content = screens.detail(schedule, course, week, { editMark(course, week) }, { saveMark(course, week, null) })
        val screen = scroller(content)
        showContent(screen)
        if (restoreY > 0) screen.post { screen.scrollTo(0, restoreY) }
    }

    private fun editMark(course: Schedule.Course, week: Int) {
        val current = saved?.schedule?.markFor(course, week)
        val fields = column().apply { setPadding(dp(20), dp(4), dp(20), dp(4)) }
        val single = RadioButton(this).apply {
            id = View.generateViewId()
            minimumHeight = dp(48)
            val date = saved?.schedule?.dateOf(week, course.day)?.displayDate() ?: "第 $week 周"
            text = "只这一节 · $date"
        }
        val all = RadioButton(this).apply {
            id = View.generateViewId()
            minimumHeight = dp(48)
            text = "这门课每一节"
        }
        val scope = RadioGroup(this).apply {
            addView(single)
            addView(all)
            check(if (current?.single != false) single.id else all.id)
        }
        val reason = field("理由（选填）", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 60).apply {
            setText(current?.reason.orEmpty())
        }
        fields.append(scope)
        fields.append(reason, 8)
        AlertDialog.Builder(this)
            .setTitle("不得翘课")
            .setView(scroller(fields))
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                saveMark(course, week, Schedule.Mark(scope.checkedRadioButtonId == single.id, reason.text.toString().trim()))
            }
            .show().window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun saveMark(course: Schedule.Course, week: Int, value: Schedule.Mark?) {
        val updated = runCatching { ScheduleStore.mark(applicationContext, course, week, value) }.getOrElse {
            showError("没能保存标记，请重试。")
            return
        }
        saved = updated
        WidgetUpdater.updateAll(applicationContext)
        renderDetail(scroll?.scrollY ?: 0)
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("退出登录？")
            .setMessage("退出后会删除这台设备上的课表和「不得翘课」标记。")
            .setNegativeButton("取消", null)
            .setPositiveButton("退出") { _, _ ->
                ScheduleStore.clear(applicationContext)
                WidgetUpdater.updateAll(applicationContext)
                saved = null
                showWeek = false
                chosenWeek = null
                page = Page.LOGIN
                render()
            }.show()
    }

    private fun returnToSchedule() {
        pending?.cancel()
        selection = null
        WindowInsetsControllerCompat(window, root).hide(WindowInsetsCompat.Type.ime())
        page = Page.SCHEDULE
        render()
    }

    private fun showContent(screen: ScrollView) {
        body.removeAllViews()
        body.addView(screen, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        scroll = screen
    }

    private fun showError(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
