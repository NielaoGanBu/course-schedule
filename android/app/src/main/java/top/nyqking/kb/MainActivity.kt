package top.nyqking.kb

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * App 本体就是课表网页（kb.nyqking.top）套一层 WebView：网页改了不用发新版 App。
 * 网页登录后通过 KbApp.postMessage 把课表交给 App，桌面小组件用这份数据。
 * KbApp 只注入给课表网站自己的页面，别的网站拿不到。
 */
class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var errorView: View
    private lateinit var updates: AppUpdates
    private val ground = Color.parseColor("#f7f8fa")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(ground, ground),
            navigationBarStyle = SystemBarStyle.light(ground, ground),
        )
        super.onCreate(savedInstanceState)
        updates = AppUpdates(this, savedInstanceState)

        val root = FrameLayout(this).apply { setBackgroundColor(ground) }
        web = WebView(this).apply {
            setBackgroundColor(ground)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString + " UsstKbApp/" + BuildConfig.VERSION_NAME
            webChromeClient = WebChromeClient() // 让网页里的 confirm()（退出登录）能弹出来
            webViewClient = Client()
        }
        errorView = buildErrorView()
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(errorView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)

        // 页面让出状态栏、导航栏和输入法的位置
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "KbApp", setOf(BuildConfig.SITE_ORIGIN)) { _, message, _, isMainFrame, _ ->
                val data = message.data
                if (isMainFrame && data != null) ScheduleStore.handleMessage(applicationContext, data)
            }
            WebViewCompat.addWebMessageListener(web, "KbUpdates", setOf(BuildConfig.SITE_ORIGIN)) { _, message, _, isMainFrame, _ ->
                if (isMainFrame && message.data == "check") updates.check(manual = true)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) web.loadUrl(BuildConfig.SITE_URL)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
        updates.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        // 先看小组件有没有漏掉刷新（要在下面重新约刷新之前看），再顺手刷新一次
        WidgetHealth.checkAndHint(this)
        WidgetUpdater.updateAll(applicationContext)
        updates.checkOnLaunch()
    }

    override fun onPause() {
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        web.destroy()
        updates.close()
        super.onDestroy()
    }

    private inner class Client : WebViewClient() {
        // 课表网站以外的链接交给系统浏览器
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (url.toString().startsWith(BuildConfig.SITE_ORIGIN + "/")) return false
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            errorView.visibility = View.GONE
        }

        // 第一次打开就没网（还没有离线缓存）时给个重试，别露出 WebView 自己的错误页
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) errorView.visibility = View.VISIBLE
        }
    }

    private fun buildErrorView(): View {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(ground)
            setPadding((32 * dp).toInt(), 0, (32 * dp).toInt(), 0)
            visibility = View.GONE
            isClickable = true
            addView(TextView(context).apply {
                text = getString(R.string.offline_title)
                textSize = 18f
                setTextColor(Color.parseColor("#0e1116"))
                gravity = android.view.Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = getString(R.string.offline_body)
                textSize = 14f
                setTextColor(Color.parseColor("#5b626d"))
                gravity = android.view.Gravity.CENTER
                setPadding(0, (8 * dp).toInt(), 0, (20 * dp).toInt())
            })
            addView(Button(context).apply {
                text = getString(R.string.offline_retry)
                setOnClickListener { web.reload() }
            })
            addView(Button(context).apply {
                text = getString(R.string.update_check)
                setOnClickListener { updates.check(manual = true) }
            })
        }
    }
}
