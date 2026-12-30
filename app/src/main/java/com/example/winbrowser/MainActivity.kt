package com.mikan3nd.winbrowser

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.content.res.Configuration
import android.os.Environment
import android.os.Message
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    companion object {
        private const val HOME_URL = "https://www.google.com"
        private const val NEW_TAB_URL = "about:winbrowser-newtab"
        private const val NEW_TAB_BASE_URL = "https://winbrowser.local/"
        private const val FILE_CHOOSER_REQUEST = 4101
        private const val SESSION_KEY = "open_tabs"
        private const val MAX_RESTORED_TABS = 8
        private const val MAX_RECENTLY_CLOSED_TABS = 10
        private val SEARCH_ENGINES = listOf("Google", "Bing", "DuckDuckGo", "Yahoo! JAPAN")
        private val SEARCH_ENGINE_IDS = listOf("google", "bing", "duckduckgo", "yahoo")
        private val OS_PROFILE_IDS = listOf("windows", "macos", "linux")
        private val OS_PROFILE_NAMES = listOf("Windows (x64)", "macOS (Intel)", "Linux (x86_64)")
        private val HARDWARE_PRESET_IDS = listOf("desktop", "gaming", "custom")
        private val HARDWARE_PRESET_NAMES = listOf(
            "標準デスクトップ (8コア / 16GB / Intel Iris Xe)",
            "ハイエンドゲーミングPC (16コア / 32GB / NVIDIA GeForce RTX 4090)",
            "カスタム"
        )
    }

    private data class BrowserTab(
        val webView: WebView,
        var title: String = "新しいタブ",
        var url: String = HOME_URL,
        var isNewTab: Boolean = false
    )

    private data class ClosedTab(val url: String, val title: String, val isNewTab: Boolean)

    private data class HardwarePreset(val cpuCores: Int, val ramGb: Int, val gpuName: String)

    private lateinit var root: FrameLayout
    private lateinit var appLayout: LinearLayout
    private lateinit var addressRow: LinearLayout
    private lateinit var toolbarScroll: HorizontalScrollView
    private lateinit var settingsScroll: HorizontalScrollView
    private lateinit var bottomBar: LinearLayout
    private lateinit var backButton: MaterialButton
    private lateinit var forwardButton: MaterialButton
    private lateinit var tabOverviewButton: MaterialButton
    private lateinit var addressBar: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var webContainer: FrameLayout

    private val tabs = mutableListOf<BrowserTab>()
    private val recentlyClosedTabs = mutableListOf<ClosedTab>()
    private var currentTabIndex = -1
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var desktopMode = true
    private var desktopUaEnabled = true
    private var javascriptEnabled = true
    private var cookiesEnabled = true
    private var fullscreen = false
    private var searchEngine = "google"
    private var defaultTextZoom = 100
    private var osProfile = "windows"
    private var hardwarePreset = "desktop"
    private var hardwareCpuCores = 8
    private var hardwareRamGb = 16
    private var hardwareGpuName = "Intel Iris Xe"
    private var backgroundPlaybackEnabled = false

    private val prefs by lazy {
        getSharedPreferences("winbrowser_settings", Context.MODE_PRIVATE)
    }
    private val currentTab: BrowserTab? get() = tabs.getOrNull(currentTabIndex)
    private val currentWebView: WebView? get() = currentTab?.webView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        desktopMode = prefs.getBoolean("desktop", true)
        desktopUaEnabled = prefs.getBoolean("windows_ua", true)
        javascriptEnabled = prefs.getBoolean("javascript", true)
        cookiesEnabled = prefs.getBoolean("cookies", true)
        searchEngine = prefs.getString("search_engine", "google")
            ?.takeIf { it in SEARCH_ENGINE_IDS } ?: "google"
        defaultTextZoom = prefs.getInt("text_zoom", 100).coerceIn(60, 200)
        osProfile = prefs.getString("os_profile", "windows")
            ?.takeIf { it in OS_PROFILE_IDS } ?: "windows"
        hardwarePreset = prefs.getString("hardware_preset", "desktop")
            ?.takeIf { it in HARDWARE_PRESET_IDS } ?: "desktop"
        hardwareCpuCores = prefs.getInt("hardware_cpu_cores", 8).coerceIn(1, 256)
        hardwareRamGb = prefs.getInt("hardware_ram_gb", 16).coerceIn(1, 1024)
        hardwareGpuName = prefs.getString("hardware_gpu_name", "Intel Iris Xe")
            ?.takeIf { it.isNotBlank() } ?: "Intel Iris Xe"
        backgroundPlaybackEnabled = prefs.getBoolean("background_playback", false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        try {
            buildInterface()
            restoreSessionOrOpenHome()
        } catch (error: Throwable) {
            showStartupError(error)
        }
    }

    private fun showStartupError(error: Throwable) {
        val details = android.util.Log.getStackTraceString(error)
        android.util.Log.e("WinBrowser", "Startup failed", error)
        val message = android.widget.TextView(this).apply {
            text = "WinBrowserを起動できませんでした。\n\n" +
                error.javaClass.simpleName + ": " + (error.message ?: "詳細なし") +
                "\n\n開発者にこの画面の内容を送ってください。\n\n" + details
            textSize = 14f
            setTextIsSelectable(true)
            setPadding(dp(24), dp(32), dp(24), dp(32))
        }
        setContentView(android.widget.ScrollView(this).apply {
            addView(message)
        })
    }

    private fun buildInterface() {
        root = FrameLayout(this)
        appLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.rgb(246, 248, 252))
        }
        progressBar = ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(65, 119, 221)
            )
        }

        // Chrome-like desktop tab strip.
        val tabStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setBackgroundColor(android.graphics.Color.rgb(25, 34, 52))
        }
        addButton(tabStrip, "＋") { openNewTab(NEW_TAB_URL) }
        toolbarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabStrip)
        }

        addressBar = EditText(this).apply {
            setSingleLine(true)
            textSize = 15f
            hint = "Google で検索または URL を入力"
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(13), 0, dp(10), 0)
            setSelectAllOnFocus(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.rgb(246, 248, 252))
                cornerRadius = dp(18).toFloat()
                setStroke(1, android.graphics.Color.rgb(224, 230, 240))
            }
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    navigate()
                    true
                } else false
            }
            onFocusChangeListener = View.OnFocusChangeListener { view, focused ->
                (view.background as? android.graphics.drawable.GradientDrawable)?.setStroke(
                    1,
                    if (focused) android.graphics.Color.rgb(100, 148, 235)
                    else android.graphics.Color.rgb(224, 230, 240)
                )
            }
        }

        addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            setBackgroundColor(android.graphics.Color.WHITE)
            addChromeAction(this, "⌂", "ホーム") { currentWebView?.loadUrl(HOME_URL) }
            addView(addressBar, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
            addChromeAction(this, "+", "新しいタブ") { openNewTab(NEW_TAB_URL) }
            addChromeAction(this, tabs.size.toString(), "タブ一覧") { showTabsDialog() }
            addChromeAction(this, "⋮", "メニュー") { showMenu() }
            elevation = dp(2).toFloat()
        }

        // Retain advanced controls in the menu instead of crowding the toolbar.
        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        addButton(settings, "PC表示") {
            desktopMode = !desktopMode
            saveSettings()
            applySettings()
            currentWebView?.reload()
            toast("PC表示: " + if (desktopMode) "ON" else "OFF")
        }
        addButton(settings, "UA切替") { showUaDialog() }
        addButton(settings, "JS切替") {
            javascriptEnabled = !javascriptEnabled
            saveSettings()
            applySettings()
            currentWebView?.reload()
            toast("JavaScript: " + if (javascriptEnabled) "ON" else "OFF")
        }
        addButton(settings, "全画面") { toggleFullscreen() }
        addButton(settings, "検索") { showFindDialog() }
        addButton(settings, "共有") { sharePage() }
        settingsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(settings)
        }

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setBackgroundColor(android.graphics.Color.WHITE)
            elevation = dp(6).toFloat()
        }
        backButton = addBottomAction(bottomBar, "戻る", "‹", "前のページへ戻る") {
            currentWebView?.let { if (it.canGoBack()) it.goBack() }
        }
        forwardButton = addBottomAction(bottomBar, "進む", "›", "次のページへ進む") {
            currentWebView?.let { if (it.canGoForward()) it.goForward() }
        }
        addBottomAction(bottomBar, "ホーム", "⌂", "ホームページを開く") {
            currentWebView?.loadUrl(HOME_URL)
        }
        addBottomAction(bottomBar, "新規", "+", "新しいタブを開く") {
            openNewTab(NEW_TAB_URL)
        }
        tabOverviewButton = addBottomAction(
            bottomBar, "タブ", "▢${tabs.size}", "タブ一覧を開く"
        ) { showTabsDialog() }
        addBottomAction(bottomBar, "メニュー", "⋮", "ブラウザメニューを開く") {
            showMenu()
        }

        webContainer = FrameLayout(this)
        appLayout.addView(toolbarScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))
        appLayout.addView(addressRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)))
        appLayout.addView(progressBar)
        appLayout.addView(settingsScroll)
        appLayout.addView(webContainer,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        appLayout.addView(bottomBar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))
        root.addView(appLayout, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)
        // Android 15+ enforces edge-to-edge for apps targeting API 35.
        // Keep browser controls below the status bar and above the navigation bar.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { view, insets ->
                val safeInsets = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                val top = if (fullscreen || fullscreenView != null) 0 else safeInsets.top
                val bottom = if (fullscreen || fullscreenView != null) 0 else safeInsets.bottom
                view.setPadding(safeInsets.left, top, safeInsets.right, bottom)
                insets
            }
            root.requestApplyInsets()
        }
        updateLayoutForOrientation(resources.configuration.orientation)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLayoutForOrientation(newConfig.orientation)
    }

    private fun updateLayoutForOrientation(orientation: Int) {
        val landscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val compactPhone = resources.configuration.screenWidthDp < 600
        addressRow.visibility = if (fullscreen) View.GONE else View.VISIBLE
        toolbarScroll.visibility = if (fullscreen || compactPhone) View.GONE else View.VISIBLE
        bottomBar.visibility = if (fullscreen || compactPhone) View.GONE else View.VISIBLE
        settingsScroll.visibility = View.GONE
        toolbarScroll.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(if (landscape) 36 else 42)
        )
        addressRow.setPadding(dp(6), dp(if (landscape) 2 else 5),
            dp(6), dp(if (landscape) 2 else 5))
        addressBar.textSize = if (landscape) 13f else 14f
        bottomBar.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(if (landscape) 60 else 64)
        )
    }

    private fun updateNavigationButtons() {
        if (!::backButton.isInitialized || !::forwardButton.isInitialized) return
        val view = currentWebView
        backButton.isEnabled = view?.canGoBack() == true
        forwardButton.isEnabled = view?.canGoForward() == true
        backButton.alpha = if (backButton.isEnabled) 1f else 0.42f
        forwardButton.alpha = if (forwardButton.isEnabled) 1f else 0.42f
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val button = MaterialButton(this).apply {
            text = when (label) {
                "UA切替" -> "▣"
                "JS切替" -> "⚙"
                "全画面" -> "⛶"
                "検索" -> "⌕"
                "共有" -> "↗"
                else -> label
            }
            textSize = 19f
            isAllCaps = false
            minWidth = dp(40); minimumWidth = dp(40); minHeight = dp(40)
            insetTop = 0; insetBottom = 0; setPadding(0, 0, 0, 0)
            gravity = Gravity.CENTER; includeFontPadding = false
            setTextColor(android.graphics.Color.rgb(48, 63, 86))
            cornerRadius = dp(18)
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(239, 243, 250))
            rippleColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(213, 226, 249))
            contentDescription = when (label) {
                "‹" -> "戻る"
                "›" -> "進む"
                "↻" -> "再読み込み"
                "★" -> "ブックマーク"
                "⋮" -> "メニュー"
                else -> label
            }
            setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)
        ))
    }

    private fun roundedSurface(color: Int, radiusDp: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }
    private fun addChromeAction(parent: LinearLayout, symbol: String, description: String, action: () -> Unit) {
        val button = MaterialButton(this).apply {
            text = symbol; textSize = 18f; isAllCaps = false; minWidth = 0; minimumWidth = 0
            insetTop = 0; insetBottom = 0; setPadding(0, 0, 0, 0); cornerRadius = dp(20)
            backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            rippleColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(232, 234, 237))
            setTextColor(android.graphics.Color.rgb(60, 64, 67)); contentDescription = description
            setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(dp(46), dp(48)))
    }
    private fun addBottomAction(
        parent: LinearLayout,
        label: String,
        symbol: String,
        description: String,
        action: () -> Unit
    ): MaterialButton {
        val button = MaterialButton(this).apply {
            text = symbol
            textSize = 25f
            isAllCaps = false
            maxLines = 1
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(52, 64, 82))
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.WHITE
            )
            rippleColor = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(220, 231, 249)
            )
            cornerRadius = dp(20)
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = dp(54)
            setPadding(0, 0, 0, 0)
            contentDescription = description
            setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
        ).apply {
            setMargins(dp(3), dp(2), dp(3), dp(2))
        })
        return button
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    @SuppressLint("SetJavaScriptEnabled")
    private fun openNewTab(url: String) {
        val view = try {
            PlaybackWebView(this) { backgroundPlaybackEnabled }
        } catch (error: Throwable) {
            showStartupError(error)
            return
        }
        configureWebView(view)
        val isNewTab = url == NEW_TAB_URL
        tabs.add(BrowserTab(view, isNewTab = isNewTab))
        switchToTab(tabs.lastIndex)
        if (isNewTab) {
            loadNewTabPage(view)
        } else {
            view.loadUrl(url)
        }
        renderTabStrip()
    }

    private fun loadNewTabPage(view: WebView) {
        view.loadDataWithBaseURL(
            NEW_TAB_BASE_URL,
            newTabHtml(),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun newTabHtml(): String = """
        <!doctype html>
        <html lang="ja">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>新しいタブ - WinBrowser</title>
          <style>
            * { box-sizing: border-box; }
            html { min-width: 0; overflow-x: hidden; }
            body {
              margin: 0; min-height: 100vh; min-height: 100dvh; color: #172033;
              font-family: Inter, Arial, "Noto Sans JP", sans-serif;
              background: radial-gradient(ellipse at 50% 0%, #e6efff 0, #f7f9fd 48%, #f7f9fd 100%);
            }
            .page { width: 100%; max-width: 980px; margin: 0 auto;
              min-height: 100vh; min-height: 100dvh;
              padding: clamp(24px, 7vh, 72px) clamp(16px, 5vw, 40px) 32px; }
            .brand { text-align: center; font-size: clamp(30px, 7vw, 48px); font-weight: 650;
              letter-spacing: -1.8px; margin: 0 0 9px; color: #1d2a43; }
            .brand span { color: #3978e8; }
            .tagline { max-width: 100%; padding: 0 8px; text-align: center; margin: 0 0 20px; color: #71809a;
              font-size: 13px; letter-spacing: .15px; }
            .clock { display: flex; align-items: center; justify-content: center;
              flex-wrap: wrap; max-width: 100%; gap: 6px 9px; margin: 0 0 22px;
              color: #7888a2; font-size: 12px; text-align: center; }
            .clock-time { flex: 0 0 auto; white-space: nowrap;
              color: #34435d; font-size: 14px; font-weight: 650; }
            #local-date { min-width: 0; max-width: 100%; overflow-wrap: anywhere; }
            form { width: 100%; max-width: 690px; margin: 0 auto; }
            .search {
              display: flex; align-items: center; gap: 12px; background: rgba(255,255,255,.94);
              border: 1px solid #e0e7f2; border-radius: 20px; padding: 0 17px;
              height: 58px; box-shadow: 0 8px 28px #27436d12;
            }
            .search:focus-within { border-color: #8bb2ff; box-shadow: 0 8px 30px #3978e826; }
            input { border: 0; outline: 0; flex: 1; min-width: 0;
              font-size: 16px; background: transparent; color: #172033; }
            .search-icon { display: grid; place-items: center; color: #7486a2; }
            .search-icon svg { width: 19px; height: 19px; }
            .search-action { width: 36px; height: 36px; border: 0; border-radius: 12px;
              display: grid; place-items: center; color: white; background: #3978e8; }
            .search-action svg { width: 17px; height: 17px; }
            .section-title { display: flex; align-items: center; justify-content: space-between;
              width: 100%; max-width: 690px; min-width: 0; margin: 30px auto 0;
              color: #34435d; font-size: 13px; font-weight: 650; }
            .shortcuts { display: grid; grid-template-columns: repeat(3,minmax(0,1fr));
              gap: 8px; margin: 10px auto 0; max-width: 690px; }
            a.shortcut { min-width: 0; padding: 12px 4px; text-align: center;
              text-decoration: none; color: #44516a; border-radius: 16px; transition: background .15s, transform .15s; }
            a.shortcut:hover { background: #eaf0fa; transform: translateY(-2px); }
            .bubble { width: 46px; height: 46px; border-radius: 15px;
              display: grid; place-items: center; margin: 0 auto 9px;
              background: linear-gradient(145deg,#e7efff,#dbe8ff); color: #2865c6; font-size: 20px; font-weight: 650; }
            .shortcut:nth-child(1) .bubble { color: #4285f4; background: #fff; border: 1px solid #e6eaf1; }
            .shortcut:nth-child(2) .bubble { color: #fff; background: #252b36; font-size: 14px; }
            .shortcut:nth-child(3) .bubble { color: #fff; background: #7b49d8; }
            .shortcut:nth-child(4) .bubble { color: #fff; background: #f06c44; }
            .shortcut:nth-child(5) .bubble { color: #fff; background: #131a24; }
            .shortcut:nth-child(6) .bubble { color: #fff; background: #526b9a; }
            .name { display: block; font-size: 12px; line-height: 1.35; overflow-wrap: anywhere; }
            .section { margin: 42px auto 0; max-width: 690px; color: #71809a;
              font-size: 13px; }
            .cards { display: grid; grid-template-columns: repeat(auto-fit,minmax(210px,1fr));
              gap: 12px; margin-top: 13px; }
            .card { background: rgba(255,255,255,.86); border: 1px solid #e5eaf3;
              border-radius: 16px; padding: 17px; min-height: 88px; line-height: 1.55; }
            .card b { display: block; color: #34435d; margin-bottom: 5px; }
            @media (min-width: 520px) { .shortcuts { grid-template-columns: repeat(6,minmax(0,1fr)); } }
            @media (max-width: 360px) {
              .page { padding: 22px 12px 24px; }
              .tagline { margin-bottom: 15px; }
              .clock { display: grid; grid-template-columns: minmax(0,1fr); gap: 2px; margin-bottom: 17px; }
              .clock > [aria-hidden="true"] { display: none; }
              #local-date { justify-self: center; text-align: center; }
              .section-title { margin-top: 22px; }
              .section { margin-top: 28px; }
              .search { height: 52px; padding: 0 13px; }
              .bubble { width: 42px; height: 42px; }
            }
            @media (orientation: landscape) and (max-height: 500px) {
              .page { padding-top: 12px; padding-bottom: 18px; }
              .brand { font-size: clamp(26px, 5vw, 36px); margin-bottom: 4px; }
              .tagline { margin-bottom: 10px; }
              .clock { gap: 4px 8px; margin-bottom: 12px; }
              .section-title { margin-top: 16px; }
              .section { margin-top: 18px; }
              .cards { gap: 8px; margin-top: 8px; }
              .card { min-height: 0; padding: 12px; }
            }
            @media (prefers-color-scheme: dark) {
              body { color: #e7ecf5; background: radial-gradient(ellipse at 50% 0%, #1d2a42, #111827 70%); }
              .brand { color: #eef3fc; } .tagline,.section,.clock { color: #a5b1c5; }
              .search,.card { background: #1b2638; border-color: #344157; }
              input { color: #eff4fc; } .name { color: #d3dcec; }
              .clock-time,.section-title { color: #e1e9f5; }
              a.shortcut:hover { background: #26344a; } .card b { color: #e1e9f5; }
            }
          </style>
        </head>
        <body>
          <main class="page">
            <h1 class="brand"><span>W</span>inBrowser</h1>
            <p class="tagline">PCサイトを、スマートフォンでも快適に。</p>
            <div class="clock" aria-label="現在日時">
              <span class="clock-time" id="local-time">--:--</span>
              <span aria-hidden="true">·</span>
              <span id="local-date">日付を表示</span>
            </div>
            <form onsubmit="event.preventDefault(); const q=this.q.value.trim(); if(!q)return; const looksLikeUrl=/^(https?:\/\/)?(localhost|(?:\d{1,3}\.){3}\d{1,3}|[\w-]+(?:\.[\w-]+)+)(:\d+)?(?:[\/?#].*)?$/i.test(q); location.href=looksLikeUrl?(q.match(/^https?:\/\//i)?q:'https://'+q):'https://www.google.com/search?q='+encodeURIComponent(q);">
              <div class="search"><span class="search-icon" aria-hidden="true"><svg viewBox="0 0 24 24" fill="none"><circle cx="10.8" cy="10.8" r="6.8" stroke="currentColor" stroke-width="1.8"/><path d="m16 16 4.2 4.2" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg></span>
                <input name="q" type="search" autocomplete="off"
                  placeholder="Google で検索または URL を入力" aria-label="検索">
                <button class="search-action" type="submit" aria-label="検索"><svg viewBox="0 0 24 24" fill="none"><path d="M5 12h13m-5-5 5 5-5 5" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg></button>
              </div>
            </form>
            <div class="section-title"><span>よく見るサイト</span><span style="font-size:11px;font-weight:400;color:#8290a7">クイックアクセス</span></div>
            <nav class="shortcuts" aria-label="ショートカット">
              <a class="shortcut" href="https://www.google.com/"><span class="bubble">G</span><span class="name">Google</span></a>
              <a class="shortcut" href="https://github.com/"><span class="bubble">GH</span><span class="name">GitHub</span></a>
              <a class="shortcut" href="https://www.yahoo.co.jp/"><span class="bubble">Y</span><span class="name">Yahoo! JAPAN</span></a>
              <a class="shortcut" href="https://tver.jp/"><span class="bubble">T</span><span class="name">TVer</span></a>
              <a class="shortcut" href="https://x.com/"><span class="bubble">X</span><span class="name">X</span></a>
              <a class="shortcut" href="https://www.wikipedia.org/"><span class="bubble">W</span><span class="name">Wikipedia</span></a>
            </nav>
            <section class="section">
              <b>WinBrowser</b>
              <div class="cards">
                <div class="card"><b>デスクトップ表示</b>PC向けレイアウトでWebサイトを表示します。</div>
                <div class="card"><b>プライベートな設定</b>Cookieや閲覧データはメニューから管理できます。</div>
              </div>
            </section>
          </main>
          <script>
            const updateClock = () => {
              const now = new Date();
              document.getElementById('local-time').textContent = now.toLocaleTimeString('ja-JP', {hour:'2-digit', minute:'2-digit'});
              document.getElementById('local-date').textContent = now.toLocaleDateString('ja-JP', {year:'numeric', month:'long', day:'numeric', weekday:'short'});
            };
            updateClock(); setInterval(updateClock, 60000);
          </script>
        </body>
        </html>
    """.trimIndent()
        .replace("https://www.google.com/search?q=", searchUrlPrefix())
        .replace("Google で検索または URL を入力", "${searchEngineName()} で検索または URL を入力")

    private fun renderTabStrip() {
        val strip = (toolbarScroll.getChildAt(0) as? LinearLayout) ?: return
        strip.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            val label = (tab.title.takeIf { !tab.isNewTab && it.isNotBlank() } ?: "新しいタブ")
                .take(18)
            val item = Button(this).apply {
                text = label
                textSize = 11f
                isAllCaps = false
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                minWidth = dp(100)
                setTextColor(if (index == currentTabIndex) android.graphics.Color.WHITE
                    else android.graphics.Color.rgb(218, 226, 239))
                setPadding(dp(10), 0, dp(10), 0)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (index == currentTabIndex) android.graphics.Color.rgb(65, 119, 221)
                        else android.graphics.Color.rgb(43, 54, 75))
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { switchToTab(index) }
                setOnLongClickListener {
                    if (tabs.size > 1) {
                        currentTabIndex = index
                        closeCurrentTab()
                        renderTabStrip()
                    }
                    true
                }
            }
            strip.addView(item, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)
            ).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        val plus = Button(this).apply {
            text = "+"
            textSize = 21f
            isAllCaps = false
            setTextColor(android.graphics.Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(android.graphics.Color.rgb(43, 54, 75))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener { openNewTab(NEW_TAB_URL) }
        }
        strip.addView(plus, LinearLayout.LayoutParams(dp(44), dp(36)))
        strip.post {
            strip.getChildAt(currentTabIndex)?.let { toolbarScroll.smoothScrollTo(it.left, 0) }
        }
        if (::tabOverviewButton.isInitialized) {
            tabOverviewButton.text = "▢${tabs.size}\nタブ"
        }
        if (::addressRow.isInitialized && addressRow.childCount > 6) {
            (addressRow.getChildAt(3) as? MaterialButton)?.text = tabs.size.toString()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(view: WebView) {
        view.settings.apply {
            userAgentString = if (desktopUaEnabled) buildProfileUserAgent()
                else WebSettings.getDefaultUserAgent(this@MainActivity)
            javaScriptEnabled = javascriptEnabled
            textZoom = defaultTextZoom
            domStorageEnabled = true
            databaseEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = desktopMode
            loadWithOverviewMode = desktopMode
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (android.os.Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(cookiesEnabled)
            setAcceptThirdPartyCookies(view, cookiesEnabled)
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView, request: WebResourceRequest
            ): Boolean = handleUrl(request.url)

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                handleUrl(Uri.parse(url))

            override fun onPageStarted(
                view: WebView, url: String, favicon: android.graphics.Bitmap?
            ) {
                if (javascriptEnabled) injectBrowserProperties(view)
                updateTab(view, url, view.title)
                if (view == currentWebView) {
                    addressBar.setText(if (tabs.firstOrNull { it.webView == view }?.isNewTab == true) "" else url)
                    progressBar.visibility = View.VISIBLE
                    updateNavigationButtons()
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                updateTab(view, url, view.title)
                if (view == currentWebView) {
                    addressBar.setText(if (tabs.firstOrNull { it.webView == view }?.isNewTab == true) "" else url)
                    progressBar.visibility = View.GONE
                    updateNavigationButtons()
                }
                if (javascriptEnabled) injectBrowserProperties(view)
                if (tabs.firstOrNull { it.webView == view }?.isNewTab != true && !url.contains("winbrowser.local")) {
                    addHistory(view.title ?: url, url)
                }
                renderTabStrip()
            }

            override fun onReceivedSslError(
                view: WebView, handler: SslErrorHandler, error: SslError
            ) {
                handler.cancel()
                toast("安全な接続を確認できないため中止しました")
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (request.isForMainFrame) toast("ページを読み込めませんでした")
            }
        }

        view.setOnLongClickListener {
            val hit = view.hitTestResult
            if (hit.type != WebView.HitTestResult.SRC_ANCHOR_TYPE &&
                hit.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                return@setOnLongClickListener false
            }
            val link = hit.extra?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: return@setOnLongClickListener false
            AlertDialog.Builder(this)
                .setItems(arrayOf("新しいタブで開く", "リンクをコピー")) { _, which ->
                    if (which == 0) openNewTab(link) else {
                        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("URL", link))
                        toast("リンクをコピーしました")
                    }
                }
                .show()
            true
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?
            ): Boolean {
                if (!isUserGesture || resultMsg == null) return false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val popup = PlaybackWebView(this@MainActivity) { backgroundPlaybackEnabled }
                configureWebView(popup)
                tabs.add(BrowserTab(popup, title = "新しいタブ", url = ""))
                switchToTab(tabs.lastIndex)
                transport.webView = popup
                resultMsg.sendToTarget()
                renderTabStrip()
                return true
            }

            override fun onProgressChanged(view: WebView?, progress: Int) {
                if (view == currentWebView) {
                    progressBar.progress = progress
                    progressBar.visibility =
                        if (progress >= 100) View.GONE else View.VISIBLE
                    title = view?.title ?: "WinBrowser"
                }
            }

            override fun onReceivedTitle(view: WebView?, pageTitle: String?) {
                if (view != null) updateTab(view, view.url, pageTitle)
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = callback
                val intent = try { params?.createIntent() } catch (_: Exception) { null }
                    ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                if (params?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST)
                    true
                } catch (_: Exception) {
                    pendingFileCallback?.onReceiveValue(null)
                    pendingFileCallback = null
                    false
                }
            }

            override fun onShowCustomView(
                view: View?, callback: CustomViewCallback?
            ) {
                if (view == null || fullscreenView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                fullscreenView = view
                fullscreenCallback = callback
                appLayout.visibility = View.GONE
                root.addView(view, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ))
                setImmersive(true)
            }

            override fun onHideCustomView() { hideVideoFullscreen() }
        }

        view.setDownloadListener(DownloadListener { url, ua, disposition, mime, _ ->
            startDownload(url, ua, disposition, mime)
        })
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        currentTabIndex = index
        webContainer.removeAllViews()
        val view = tabs[index].webView
        (view.parent as? ViewGroup)?.removeView(view)
        webContainer.addView(view, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        addressBar.setText(if (tabs[index].isNewTab) "" else (view.url ?: ""))
        addressBar.hint = if (tabs[index].isNewTab) "Google で検索または URL を入力" else ""
        renderTabStrip()
        title = view.title ?: "WinBrowser"
        progressBar.visibility = View.GONE
        updateNavigationButtons()
    }

    private fun updateTab(view: WebView, url: String?, titleText: String?) {
        val tab = tabs.firstOrNull { it.webView == view } ?: return
        if (tab.isNewTab && url?.startsWith("http") == true && !url.startsWith(NEW_TAB_BASE_URL)) {
            tab.isNewTab = false
        }
        tab.url = url ?: tab.url
        tab.title = titleText?.takeIf { it.isNotBlank() } ?: tab.url
    }

    private fun restoreSessionOrOpenHome() {
        val saved = try { JSONArray(prefs.getString(SESSION_KEY, "[]")) }
            catch (_: Exception) { JSONArray() }
        if (saved.length() == 0) {
            openNewTab(HOME_URL)
            return
        }
        val start = (saved.length() - MAX_RESTORED_TABS).coerceAtLeast(0)
        val restoredActive = (prefs.getInt("session_active", 0) - start)
            .coerceIn(0, saved.length() - start - 1)
        for (i in start until saved.length()) {
            val item = saved.optJSONObject(i) ?: continue
            val url = item.optString("url", HOME_URL)
            openNewTab(if (url == NEW_TAB_URL) NEW_TAB_URL else url)
        }
        if (tabs.isEmpty()) openNewTab(HOME_URL)
        else switchToTab(restoredActive.coerceIn(0, tabs.lastIndex))
    }

    private fun saveSession() {
        if (tabs.isEmpty()) return
        val start = (tabs.size - MAX_RESTORED_TABS).coerceAtLeast(0)
        val saved = JSONArray()
        for (i in start until tabs.size) {
            val tab = tabs[i]
            val pageUrl = if (tab.isNewTab) NEW_TAB_URL else
                (tab.webView.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: tab.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: HOME_URL)
            saved.put(JSONObject().put("url", pageUrl).put("title", tab.title))
        }
        prefs.edit()
            .putString(SESSION_KEY, saved.toString())
            .putInt("session_active", (currentTabIndex - start).coerceIn(0, saved.length() - 1))
            .commit()
    }

    private fun showTabsDialog() {
        if (tabs.isEmpty()) return
        var dialogRef: android.app.AlertDialog? = null
        val scroll = android.widget.ScrollView(this)
        val grid = android.widget.GridLayout(this).apply {
            columnCount = 2
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        tabs.forEachIndexed { index, tab ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (index == currentTabIndex) android.graphics.Color.rgb(232, 240, 254) else android.graphics.Color.rgb(241, 243, 244))
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(if (index == currentTabIndex) 2 else 1), if (index == currentTabIndex) android.graphics.Color.rgb(66, 133, 244) else android.graphics.Color.rgb(224, 227, 231))
                }
                val header = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
                val title = android.widget.TextView(this@MainActivity).apply {
                    text = tab.title.takeIf { it.isNotBlank() } ?: "新しいタブ"
                    textSize = 13f; setTextColor(android.graphics.Color.rgb(32, 33, 36))
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                }
                val close = android.widget.TextView(this@MainActivity).apply {
                    text = "×"; textSize = 24f; gravity = Gravity.CENTER
                    setTextColor(android.graphics.Color.rgb(95, 99, 104))
                    setOnClickListener { currentTabIndex = index; closeCurrentTab(); dialogRef?.dismiss() }
                }
                header.addView(title); header.addView(close, LinearLayout.LayoutParams(dp(30), dp(42)))
                addView(header)
                addView(android.widget.TextView(this@MainActivity).apply {
                    text = if (tab.isNewTab) "新しいタブ" else (tab.webView.url ?: tab.url)
                    textSize = 10f; setTextColor(android.graphics.Color.rgb(95, 99, 104))
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                })
                setOnClickListener { switchToTab(index); dialogRef?.dismiss() }
            }
            grid.addView(card, android.widget.GridLayout.LayoutParams().apply {
                width = 0; height = dp(112); columnSpec = android.widget.GridLayout.spec(index % 2, 1f)
                setMargins(dp(5), dp(5), dp(5), dp(5))
            })
        }
        val add = MaterialButton(this).apply { text = "＋  新しいタブ"; isAllCaps = false; setOnClickListener { dialogRef?.dismiss(); openNewTab(NEW_TAB_URL) } }
        grid.addView(add, android.widget.GridLayout.LayoutParams().apply { width = ViewGroup.LayoutParams.MATCH_PARENT; columnSpec = android.widget.GridLayout.spec(0, 2); setMargins(dp(5), dp(8), dp(5), dp(5)) })
        scroll.addView(grid)
        dialogRef = AlertDialog.Builder(this).setTitle("タブ (${tabs.size})").setView(scroll).setNegativeButton("閉じる", null).setNeutralButton("すべて閉じる") { _, _ -> confirmCloseAllTabs() }.create()
        dialogRef?.show()
    }
    private fun closeCurrentTab() {
        if (tabs.isEmpty()) return
        val currentIndex = currentTabIndex.coerceIn(0, tabs.lastIndex)
        val removed = tabs[currentIndex]
        rememberClosedTab(removed)
        tabs.removeAt(currentIndex)
        webContainer.removeView(removed.webView)
        removed.webView.stopLoading()
        removed.webView.destroy()
        if (tabs.isEmpty()) {
            currentTabIndex = -1
            openNewTab(NEW_TAB_URL)
        } else switchToTab((currentIndex - 1).coerceAtLeast(0))
    }

    private fun rememberClosedTab(tab: BrowserTab) {
        val url = if (tab.isNewTab) NEW_TAB_URL else
            (tab.webView.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: tab.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: HOME_URL)
        recentlyClosedTabs.add(0, ClosedTab(url, tab.title, tab.isNewTab))
        while (recentlyClosedTabs.size > MAX_RECENTLY_CLOSED_TABS) {
            recentlyClosedTabs.removeAt(recentlyClosedTabs.lastIndex)
        }
    }

    private fun showRecentlyClosedTabs() {
        if (recentlyClosedTabs.isEmpty()) {
            toast("閉じたタブはありません")
            return
        }
        val labels = recentlyClosedTabs.mapIndexed { index, tab ->
            "${index + 1}. " + (tab.title.takeIf { it.isNotBlank() } ?: tab.url)
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("最近閉じたタブ")
            .setItems(labels) { _, which ->
                val tab = recentlyClosedTabs.removeAt(which)
                openNewTab(if (tab.isNewTab) NEW_TAB_URL else tab.url)
            }
            .setNeutralButton("履歴を消去") { _, _ -> recentlyClosedTabs.clear() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun confirmCloseAllTabs() {
        AlertDialog.Builder(this)
            .setTitle("すべてのタブを閉じる")
            .setMessage("開いているタブをすべて閉じて、新しいタブを開きます。")
            .setPositiveButton("すべて閉じる") { _, _ ->
                tabs.filterIndexed { index, _ -> index != currentTabIndex }
                    .forEach(::rememberClosedTab)
                currentTab?.let(::rememberClosedTab)
                webContainer.removeAllViews()
                tabs.forEach {
                    it.webView.stopLoading()
                    (it.webView.parent as? ViewGroup)?.removeView(it.webView)
                    it.webView.destroy()
                }
                tabs.clear()
                currentTabIndex = -1
                openNewTab(NEW_TAB_URL)
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun handleUrl(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase()
        return when (scheme) {
            "http", "https" -> false
            "mailto", "tel", "sms", "smsto", "geo" -> {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                } catch (_: Exception) {
                    toast("このリンクを開けるアプリがありません")
                }
                true
            }
            else -> {
                toast("外部アプリへの移動はブロックしました")
                true
            }
        }
    }

    private fun navigate() {
        val input = addressBar.text.toString().trim()
        if (input.isBlank()) return
        val isHttpUrl = input.startsWith("https://", true) || input.startsWith("http://", true)
        val addressPart = input.substringBefore('/')
        val isIpAddress = addressPart.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$"))
        val isUrl = isHttpUrl || (!input.contains(" ") &&
            (input.contains(".") || addressPart.startsWith("localhost", true) || isIpAddress))
        val target = if (isUrl) {
            if (input.startsWith("http://", true) ||
                input.startsWith("https://", true)) input else "https://" + input
        } else searchUrlPrefix() + Uri.encode(input)
        currentWebView?.loadUrl(target)
        addressBar.clearFocus()
    }

    private fun searchUrlPrefix(): String = when (searchEngine) {
        "bing" -> "https://www.bing.com/search?q="
        "duckduckgo" -> "https://duckduckgo.com/?q="
        "yahoo" -> "https://search.yahoo.co.jp/search?p="
        else -> "https://www.google.com/search?q="
    }

    private fun searchEngineName(): String {
        val index = SEARCH_ENGINE_IDS.indexOf(searchEngine).coerceAtLeast(0)
        return SEARCH_ENGINES[index]
    }

    private fun showSearchEngineDialog() {
        val selected = SEARCH_ENGINE_IDS.indexOf(searchEngine).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("検索エンジン")
            .setSingleChoiceItems(SEARCH_ENGINES.toTypedArray(), selected) { dialog, which ->
                searchEngine = SEARCH_ENGINE_IDS[which]
                saveSettings()
                currentTab?.takeIf { it.isNewTab }?.let { loadNewTabPage(it.webView) }
                dialog.dismiss()
                toast("検索エンジン: ${searchEngineName()}")
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun applySettings() {
        tabs.forEach { tab ->
            tab.webView.settings.apply {
                userAgentString = if (desktopUaEnabled) buildProfileUserAgent()
                    else WebSettings.getDefaultUserAgent(this@MainActivity)
                javaScriptEnabled = javascriptEnabled
                useWideViewPort = desktopMode
                loadWithOverviewMode = desktopMode
            }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(cookiesEnabled)
            tabs.forEach { setAcceptThirdPartyCookies(it.webView, cookiesEnabled) }
        }
    }

    private fun buildProfileUserAgent(): String {
        val actual = WebSettings.getDefaultUserAgent(this)
        val osToken = when (osProfile) {
            "macos" -> "Macintosh; Intel Mac OS X 10_15_7"
            "linux" -> "X11; Linux x86_64"
            else -> "Windows NT 10.0; Win64; x64"
        }
        return actual.replaceFirst(
            Regex("^Mozilla/5\\.0 \\([^)]*\\)"),
            "Mozilla/5.0 ($osToken)"
        ).replace("Version/4.0 ", "").replace(" Mobile", "")
    }

    private fun saveSettings() {
        prefs.edit()
            .putBoolean("desktop", desktopMode)
            .putBoolean("windows_ua", desktopUaEnabled)
            .putBoolean("javascript", javascriptEnabled)
            .putBoolean("cookies", cookiesEnabled)
            .putString("search_engine", searchEngine)
            .putInt("text_zoom", defaultTextZoom)
            .putString("os_profile", osProfile)
            .putString("hardware_preset", hardwarePreset)
            .putInt("hardware_cpu_cores", hardwareCpuCores)
            .putInt("hardware_ram_gb", hardwareRamGb)
            .putString("hardware_gpu_name", hardwareGpuName)
            .putBoolean("background_playback", backgroundPlaybackEnabled)
            .apply()
    }

    private fun injectBrowserProperties(view: WebView) {
        val platform = when (osProfile) {
            "macos" -> "MacIntel"
            "linux" -> "Linux x86_64"
            else -> "Win32"
        }
        val gpu = hardwareGpuName
        val vendor = when {
            gpu.contains("nvidia", ignoreCase = true) -> "NVIDIA Corporation"
            gpu.contains("apple", ignoreCase = true) -> "Apple Inc."
            gpu.contains("intel", ignoreCase = true) -> "Intel Inc."
            else -> "Google Inc."
        }
        val js = """
            (() => {
              try {
                const defineGetter = (object, name, value) => Object.defineProperty(object, name, {
                  get: () => value, configurable: true
                });
                defineGetter(Navigator.prototype, 'platform', ${JSONObject.quote(platform)});
                defineGetter(Navigator.prototype, 'hardwareConcurrency', $hardwareCpuCores);
                defineGetter(Navigator.prototype, 'deviceMemory', $hardwareRamGb);
                const gpuVendor = ${JSONObject.quote(vendor)};
                const gpuRenderer = ${JSONObject.quote(gpu)};
                const hookWebGL = (prototype) => {
                  if (!prototype || !prototype.getParameter || prototype.__winBrowserHooked) return;
                  const original = prototype.getParameter;
                  prototype.getParameter = function(parameter) {
                    if (parameter === 37445) return gpuVendor;
                    if (parameter === 37446) return gpuRenderer;
                    return original.call(this, parameter);
                  };
                  Object.defineProperty(prototype, '__winBrowserHooked', { value: true });
                };
                hookWebGL(window.WebGLRenderingContext && WebGLRenderingContext.prototype);
                hookWebGL(window.WebGL2RenderingContext && WebGL2RenderingContext.prototype);
                if (${backgroundPlaybackEnabled}) {
                  defineGetter(Document.prototype, 'hidden', false);
                  defineGetter(Document.prototype, 'visibilityState', 'visible');
                  document.addEventListener('visibilitychange', (event) => event.stopImmediatePropagation(), true);
                }
              } catch (e) {}
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    private fun showUaDialog() {
        val profileName = when (osProfile) {
            "macos" -> "macOS"
            "linux" -> "Linux"
            else -> "Windows"
        }
        val options = arrayOf("選択中OSのデスクトップUA ($profileName)", "Android標準 WebView")
        AlertDialog.Builder(this)
            .setTitle("User-Agent / OS偽装")
            .setSingleChoiceItems(options, if (desktopUaEnabled) 0 else 1) { dialog, which ->
                desktopUaEnabled = which == 0
                saveSettings()
                applySettings()
                currentWebView?.reload()
                dialog.dismiss()
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun addBookmark() {
        val view = currentWebView ?: return
        val url = view.url ?: return
        val data = readArray("bookmarks")
        val exists = (0 until data.length()).any {
            data.optJSONObject(it)?.optString("url") == url
        }
        if (!exists) {
            data.put(JSONObject().put("title", view.title?.takeIf { it.isNotBlank() } ?: url).put("url", url))
            writeArray("bookmarks", data)
        }
        toast("ブックマークに保存しました")
    }

    private fun showBookmarks() {
        val data = readArray("bookmarks")
        if (data.length() == 0) { toast("ブックマークはありません"); return }
        val entries = (0 until data.length()).mapNotNull { index ->
            data.optJSONObject(index)?.let { index to it }
        }
        AlertDialog.Builder(this)
            .setTitle("ブックマーク")
            .setItems(entries.map { it.second.optString("title") }.toTypedArray()) { _, which ->
                currentWebView?.loadUrl(entries[which].second.optString("url"))
            }
            .setNeutralButton("全削除") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("ブックマークをすべて削除")
                    .setMessage("保存したブックマークをすべて削除します。")
                    .setPositiveButton("削除") { _, _ ->
                        writeArray("bookmarks", JSONArray())
                        toast("ブックマークを削除しました")
                    }
                    .setNegativeButton("キャンセル", null)
                    .show()
            }
            .setPositiveButton("管理") { _, _ -> showBookmarkManager() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showBookmarkManager() {
        val data = readArray("bookmarks")
        val entries = (0 until data.length()).mapNotNull { index ->
            data.optJSONObject(index)?.let { index to it }
        }
        if (entries.isEmpty()) { toast("ブックマークはありません"); return }
        AlertDialog.Builder(this)
            .setTitle("管理するブックマークを選択")
            .setItems(entries.map { it.second.optString("title") }.toTypedArray()) { _, which ->
                showBookmarkActions(entries[which].first)
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showBookmarkActions(index: Int) {
        val item = readArray("bookmarks").optJSONObject(index) ?: return
        val title = item.optString("title", item.optString("url"))
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(arrayOf("開く", "名前を変更", "削除")) { _, which ->
                when (which) {
                    0 -> currentWebView?.loadUrl(item.optString("url"))
                    1 -> renameBookmark(index, title)
                    2 -> confirmDeleteBookmark(index, title)
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun renameBookmark(index: Int, oldTitle: String) {
        val input = EditText(this).apply {
            setSingleLine(true)
            setText(oldTitle)
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle("ブックマーク名を変更")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val data = readArray("bookmarks")
                data.optJSONObject(index)?.put("title", input.text.toString().trim().ifBlank { oldTitle })
                writeArray("bookmarks", data)
                toast("名前を更新しました")
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun confirmDeleteBookmark(index: Int, title: String) {
        AlertDialog.Builder(this)
            .setTitle("ブックマークを削除")
            .setMessage("「$title」を削除しますか？")
            .setPositiveButton("削除") { _, _ ->
                val data = readArray("bookmarks")
                val updated = JSONArray()
                for (i in 0 until data.length()) {
                    if (i != index) data.optJSONObject(i)?.let { updated.put(it) }
                }
                writeArray("bookmarks", updated)
                toast("ブックマークを削除しました")
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun addHistory(pageTitle: String, url: String) {
        if (!url.startsWith("http")) return
        val old = readArray("history")
        val updated = JSONArray()
        updated.put(JSONObject().put("title", pageTitle).put("url", url))
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("url") != url && updated.length() < 200) updated.put(item)
        }
        writeArray("history", updated)
    }

    private fun showHistory() {
        val data = readArray("history")
        if (data.length() == 0) { toast("閲覧履歴はありません"); return }
        val entries = (0 until data.length()).mapNotNull { data.optJSONObject(it) }
        AlertDialog.Builder(this)
            .setTitle("閲覧履歴")
            .setItems(entries.map { it.optString("title") }.toTypedArray()) { _, which ->
                currentWebView?.loadUrl(entries[which].optString("url"))
            }
            .setNeutralButton("履歴を削除") { _, _ ->
                writeArray("history", JSONArray())
                toast("履歴を削除しました")
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun readArray(key: String): JSONArray = try {
        JSONArray(prefs.getString(key, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun writeArray(key: String, value: JSONArray) {
        prefs.edit().putString(key, value.toString()).apply()
    }

    private fun showFindDialog() {
        val input = EditText(this).apply { hint = "ページ内の検索文字" }
        AlertDialog.Builder(this)
            .setTitle("ページ内検索")
            .setView(input)
            .setPositiveButton("検索") { _, _ ->
                val query = input.text.toString()
                if (query.isNotBlank()) currentWebView?.findAllAsync(query)
            }
            .setNeutralButton("検索解除") { _, _ -> currentWebView?.clearMatches() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun sharePage() {
        val url = currentWebView?.url ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        startActivity(Intent.createChooser(intent, "ページを共有"))
    }

    private fun adjustTextZoom(delta: Int) {
        val zoom = (defaultTextZoom + delta).coerceIn(60, 200)
        defaultTextZoom = zoom
        tabs.forEach { it.webView.settings.textZoom = zoom }
        prefs.edit().putInt("text_zoom", zoom).apply()
        toast("文字サイズ: ${zoom}%")
    }

    private fun resetTextZoom() {
        defaultTextZoom = 100
        tabs.forEach { it.webView.settings.textZoom = 100 }
        prefs.edit().putInt("text_zoom", 100).apply()
        toast("文字サイズを標準に戻しました")
    }

    private fun printCurrentPage() {
        val view = currentWebView ?: return
        try {
            val manager = getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager
            val title = (view.title?.takeIf { it.isNotBlank() } ?: "WinBrowser").take(80)
            manager.print(
                title,
                view.createPrintDocumentAdapter(title),
                android.print.PrintAttributes.Builder().build()
            )
        } catch (_: Exception) {
            toast("印刷を開始できませんでした")
        }
    }

    private fun clearBrowsingHistory() {
        writeArray("history", JSONArray())
        toast("閲覧履歴を削除しました")
    }

    private fun showPageActionsMenu() {
        val actions = arrayOf(
            "ページ内検索", "次の一致箇所", "前の一致箇所", "検索解除",
            "文字サイズを拡大", "文字サイズを縮小", "文字サイズを標準に戻す",
            "印刷", "共有", "進む", "再読み込み", "URLをコピー", "全画面表示"
        )
        AlertDialog.Builder(this)
            .setTitle("ページ操作")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> showFindDialog()
                    1 -> currentWebView?.findNext(true)
                    2 -> currentWebView?.findNext(false)
                    3 -> currentWebView?.clearMatches()
                    4 -> adjustTextZoom(10)
                    5 -> adjustTextZoom(-10)
                    6 -> resetTextZoom()
                    7 -> printCurrentPage()
                    8 -> sharePage()
                    9 -> currentWebView?.let {
                        if (it.canGoForward()) it.goForward() else toast("次のページはありません")
                    }
                    10 -> currentWebView?.reload()
                    11 -> copyUrl()
                    12 -> toggleFullscreen()
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showBrowserSettingsMenu() {
        val osName = OS_PROFILE_NAMES[OS_PROFILE_IDS.indexOf(osProfile).coerceAtLeast(0)]
        val items = arrayOf(
            "PC表示: " + if (desktopMode) "オン" else "オフ",
            "User-Agentを切り替え",
            "JavaScript: " + if (javascriptEnabled) "オン" else "オフ",
            "検索エンジン: ${searchEngineName()}",
            "OS偽装: $osName"
        )
        AlertDialog.Builder(this)
            .setTitle("表示・ブラウザ設定")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        desktopMode = !desktopMode
                        saveSettings()
                        applySettings()
                        currentWebView?.reload()
                        toast("PC表示: " + if (desktopMode) "ON" else "OFF")
                    }
                    1 -> showUaDialog()
                    2 -> {
                        javascriptEnabled = !javascriptEnabled
                        saveSettings()
                        applySettings()
                        currentWebView?.reload()
                        toast("JavaScript: " + if (javascriptEnabled) "ON" else "OFF")
                    }
                    3 -> showSearchEngineDialog()
                    4 -> showOsProfileDialog()
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showDeviceSettingsDialog() {
        val hardwareName = if (hardwarePreset == "custom") {
            "カスタム (${hardwareCpuCores}コア / ${hardwareRamGb}GB / $hardwareGpuName)"
        } else HARDWARE_PRESET_NAMES[HARDWARE_PRESET_IDS.indexOf(hardwarePreset).coerceAtLeast(0)]
        lateinit var dialog: AlertDialog
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        fun addProfileAction(icon: String, description: String, detail: String, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(4), dp(12), dp(4))
                background = roundedSurface(android.graphics.Color.rgb(245, 247, 250), 16)
                val button = MaterialButton(this@MainActivity).apply {
                    text = icon; textSize = 20f; isAllCaps = false
                    minWidth = 0; minimumWidth = 0; minHeight = 0; insetTop = 0; insetBottom = 0
                    setPadding(0, 0, 0, 0); cornerRadius = dp(22)
                    backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(232, 238, 247))
                    rippleColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(210, 222, 240))
                    setTextColor(android.graphics.Color.rgb(45, 65, 92)); contentDescription = description
                    setOnClickListener { dialog.dismiss(); action() }
                }
                addView(button, LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(android.widget.TextView(this@MainActivity).apply {
                    text = detail; textSize = 13f; setTextColor(android.graphics.Color.rgb(45, 50, 58))
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(12), 0, 0, 0)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            controls.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)).apply { bottomMargin = dp(10) })
        }
        addProfileAction("⊞", "Windows x64 OS偽装", (if (osProfile == "windows") "✓ " else "") + "Windows (x64)") {
            applyOsProfile("windows")
        }
        addProfileAction("⌘", "macOS OS偽装", (if (osProfile == "macos") "✓ " else "") + "macOS (Intel)") {
            applyOsProfile("macos")
        }
        addProfileAction("🐧", "Linux OS偽装", (if (osProfile == "linux") "✓ " else "") + "Linux (x86_64)") {
            applyOsProfile("linux")
        }
        addProfileAction("▤", "ハードウェア設定", "ハードウェア: $hardwareName") { showHardwarePresetDialog() }
        addProfileAction("✎", "カスタム値を入力", "CPU・RAM・GPUをカスタマイズ") { showCustomHardwareDialog() }
        val playback = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(8), 0)
            addView(android.widget.TextView(this@MainActivity).apply { text = "バックグラウンド再生"; textSize = 14f; setTextColor(android.graphics.Color.rgb(45, 50, 58)) }, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(android.widget.Switch(this@MainActivity).apply { isChecked = backgroundPlaybackEnabled; setOnCheckedChangeListener { _, checked -> setBackgroundPlaybackEnabled(checked) } })
        }
        controls.addView(playback, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        dialog = AlertDialog.Builder(this).setTitle("OS・デバイスプロファイル").setView(controls).setNegativeButton("閉じる", null).create()
        dialog.show()
    }
    private fun applyOsProfile(profile: String) {
        if (profile !in OS_PROFILE_IDS) return
        osProfile = profile
        desktopUaEnabled = true
        saveSettings()
        applySettings()
        tabs.forEach { it.webView.reload() }
        toast("${OS_PROFILE_NAMES[OS_PROFILE_IDS.indexOf(profile)]} を適用しました")
    }

    private fun showOsProfileDialog() {
        val dialogLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        OS_PROFILE_IDS.forEachIndexed { index, profile ->
            val button = MaterialButton(this).apply {
                text = (if (osProfile == profile) "✓  " else "") + OS_PROFILE_NAMES[index]
                textSize = 16f
                isAllCaps = false
                minHeight = dp(56)
                insetTop = 0; insetBottom = 0
                cornerRadius = dp(18)
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    if (osProfile == profile) android.graphics.Color.rgb(225, 236, 252)
                    else android.graphics.Color.rgb(245, 247, 250)
                )
                setTextColor(android.graphics.Color.rgb(45, 55, 70))
                setOnClickListener { applyOsProfile(profile); (it.parent as? View)?.let { _ -> } }
            }
            dialogLayout.addView(button, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)
            ).apply { bottomMargin = dp(10) })
            button.setOnClickListener {
                applyOsProfile(profile)
                (dialogLayout.parent as? View)?.let { }
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle("OS偽装").setView(dialogLayout)
            .setNegativeButton("閉じる", null).create()
        OS_PROFILE_IDS.forEachIndexed { index, profile ->
            (dialogLayout.getChildAt(index) as? MaterialButton)?.setOnClickListener {
                applyOsProfile(profile)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showHardwarePresetDialog() {
        val selected = HARDWARE_PRESET_IDS.indexOf(hardwarePreset).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("ハードウェア偽装プリセット")
            .setSingleChoiceItems(HARDWARE_PRESET_NAMES.toTypedArray(), selected) { dialog, which ->
                val id = HARDWARE_PRESET_IDS[which]
                if (id == "custom") {
                    dialog.dismiss()
                    showCustomHardwareDialog()
                } else {
                    val preset = if (id == "gaming") HardwarePreset(16, 32, "NVIDIA GeForce RTX 4090") else HardwarePreset(8, 16, "Intel Iris Xe")
                    hardwarePreset = id
                    hardwareCpuCores = preset.cpuCores
                    hardwareRamGb = preset.ramGb
                    hardwareGpuName = preset.gpuName
                    saveSettings()
                    tabs.forEach { it.webView.reload() }
                    dialog.dismiss()
                    toast("ハードウェア偽装を更新しました")
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun showCustomHardwareDialog() {
        val cpuInput = EditText(this).apply {
            hint = "CPUコア数 (1〜256)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(hardwareCpuCores.toString())
        }
        val ramInput = EditText(this).apply {
            hint = "RAM容量 GB (1〜1024)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(hardwareRamGb.toString())
        }
        val gpuInput = EditText(this).apply {
            hint = "GPU名"
            setSingleLine(true)
            setText(hardwareGpuName)
        }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(cpuInput)
            addView(ramInput)
            addView(gpuInput)
        }
        AlertDialog.Builder(this)
            .setTitle("カスタムハードウェア")
            .setView(fields)
            .setPositiveButton("保存") { _, _ ->
                val cores = cpuInput.text.toString().toIntOrNull()
                val ram = ramInput.text.toString().toIntOrNull()
                val gpu = gpuInput.text.toString().trim()
                if (cores == null || ram == null || cores !in 1..256 || ram !in 1..1024 || gpu.isBlank()) {
                    toast("CPUは1〜256、RAMは1〜1024、GPU名は必須です")
                    return@setPositiveButton
                }
                hardwarePreset = "custom"
                hardwareCpuCores = cores
                hardwareRamGb = ram
                hardwareGpuName = gpu.take(100)
                saveSettings()
                tabs.forEach { it.webView.reload() }
                toast("カスタム値を保存しました")
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun setBackgroundPlaybackEnabled(enabled: Boolean) {
        backgroundPlaybackEnabled = enabled
        saveSettings()
        if (enabled) {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5202)
            }
        } else {
            stopService(Intent(this, BackgroundPlaybackService::class.java))
        }
        tabs.forEach { it.webView.reload() }
        toast("バックグラウンド再生: " + if (enabled) "ON" else "OFF")
    }

    private fun startBackgroundPlaybackService() {
        if (!backgroundPlaybackEnabled) return
        try {
            val intent = Intent(this, BackgroundPlaybackService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) startForegroundService(intent)
            else startService(intent)
        } catch (error: Exception) {
            android.util.Log.e("WinBrowser", "Unable to start playback service", error)
        }
    }

    private fun showPrivacyMenu() {
        val items = arrayOf(
            "Cookieの許可: " + if (cookiesEnabled) "オン" else "オフ",
            "キャッシュ削除", "Cookie・サイトデータ削除", "閲覧履歴を削除"
        )
        AlertDialog.Builder(this)
            .setTitle("プライバシーとデータ")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        cookiesEnabled = !cookiesEnabled
                        CookieManager.getInstance().apply {
                            setAcceptCookie(cookiesEnabled)
                            tabs.forEach { setAcceptThirdPartyCookies(it.webView, cookiesEnabled) }
                        }
                        saveSettings()
                        toast("Cookie: " + if (cookiesEnabled) "許可" else "拒否")
                    }
                    1 -> {
                        tabs.forEach { it.webView.clearCache(true) }
                        toast("キャッシュを削除しました")
                    }
                    2 -> confirmClearSiteData()
                    3 -> clearBrowsingHistory()
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showMenu() {
        val scroll = android.widget.ScrollView(this)
        val menu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(6), dp(6), dp(6)); setBackgroundColor(android.graphics.Color.WHITE) }
        fun item(label: String, symbol: String, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0); minimumHeight = dp(52); isClickable = true; isFocusable = true
                val icon = android.widget.TextView(this@MainActivity).apply { text = symbol; textSize = 21f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.rgb(95, 99, 104)) }
                val labelView = android.widget.TextView(this@MainActivity).apply { text = label; textSize = 15f; setTextColor(android.graphics.Color.rgb(32, 33, 36)); setPadding(dp(18), 0, 0, 0) }
                addView(icon, LinearLayout.LayoutParams(dp(30), dp(48))); addView(labelView, LinearLayout.LayoutParams(0, dp(48), 1f))
                setOnClickListener { action() }
            }
            menu.addView(row)
        }
        fun separator() { menu.addView(View(this).apply { setBackgroundColor(android.graphics.Color.rgb(232, 234, 237)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { setMargins(dp(12), dp(5), dp(12), dp(5)) }) }
        item("新しいタブ", "＋") { openNewTab(NEW_TAB_URL) }
        item("新しいシークレットタブ（未対応）", "◉") { toast("シークレットモードは未対応です") }
        separator()
        item("履歴", "◷") { showHistory() }
        item("閲覧履歴データを削除", "▤") { clearBrowsingHistory() }
        item("サイトの設定", "⚙") { showBrowserSettingsMenu() }
        separator()
        item("ダウンロード", "↓") { openDownloads() }
        item("ブックマーク", "★") { showBookmarks() }
        item("最近使ったタブ", "▣") { showTabsDialog() }
        separator()
        item("共有…", "↗") { sharePage() }
        item("ページ内検索", "⌕") { showFindDialog() }
        item("翻訳…", "文") { toast("翻訳はWebページ側の機能をご利用ください") }
        item("表示・ブラウザ設定", "⚙") { showBrowserSettingsMenu() }
        item("OS・デバイスプロファイル", "▦") { showDeviceSettingsDialog() }
        item("プライバシーとデータ", "◈") { showPrivacyMenu() }
        separator()
        item("WinBrowserについて", "ⓘ") { AlertDialog.Builder(this).setTitle("WinBrowserについて").setMessage("WinBrowser\\n開発者: mikan3nd\\nパッケージ: com.mikan3nd.winbrowser\\n\\nUIコンポーネント: Material Components for Android 1.12.0\\nライセンス: Apache License 2.0").setNeutralButton("OSSライセンス") { _, _ -> showThirdPartyLicense() }.setPositiveButton("閉じる", null).show() }
        scroll.addView(menu)
        val popup = android.widget.PopupWindow(scroll, minOf(resources.displayMetrics.widthPixels - dp(24), dp(360)), minOf(resources.displayMetrics.heightPixels - dp(120), dp(620)), true).apply {
            elevation = dp(12).toFloat(); setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply { setColor(android.graphics.Color.WHITE); cornerRadius = dp(20).toFloat() }); isOutsideTouchable = true
        }
        popup.showAtLocation(root, Gravity.TOP or Gravity.END, dp(12), root.paddingTop + dp(8))
    }
    private fun showThirdPartyLicense() {
        val licenseText = resources.openRawResource(R.raw.material_components_license)
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val text = "Material Components for Android 1.12.0\n" +
            "Credit: Material Components for Android project and contributors\n" +
            "https://github.com/material-components/material-components-android\n\n" +
            licenseText
        AlertDialog.Builder(this)
            .setTitle("OSSライセンス")
            .setMessage(text)
            .setPositiveButton("閉じる", null)
            .show()
    }

    private fun copyUrl() {
        val url = currentWebView?.url ?: return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("URL", url))
        toast("URLをコピーしました")
    }

    private fun confirmClearSiteData() {
        AlertDialog.Builder(this)
            .setTitle("サイトデータを削除")
            .setMessage("Cookie、キャッシュ、フォームデータ、Web Storageを削除します。ログイン状態が解除される場合があります。")
            .setPositiveButton("削除") { _, _ ->
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                    android.webkit.WebStorage.getInstance().deleteAllData()
                    runOnUiThread { toast("サイトデータを削除しました") }
                }
                tabs.forEach {
                    it.webView.clearCache(true)
                    it.webView.clearFormData()
                }
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun startDownload(
        url: String, userAgent: String?, disposition: String?, mimeType: String?
    ) {
        try {
            val filename = URLUtil.guessFileName(url, disposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url))
            request.setTitle(filename)
            request.setMimeType(mimeType)
            userAgent?.let { request.addRequestHeader("User-Agent", it) }
            CookieManager.getInstance().getCookie(url)?.let {
                request.addRequestHeader("Cookie", it)
            }
            request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
            )
            request.setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS, filename
            )
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            toast("ダウンロードを開始しました")
        } catch (_: Exception) { toast("ダウンロードを開始できませんでした") }
    }

    private fun openDownloads() {
        try {
            startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        } catch (_: Exception) { toast("一覧を開けませんでした") }
    }

    private fun toggleFullscreen() {
        fullscreen = !fullscreen
        addressRow.visibility = if (fullscreen) View.GONE else View.VISIBLE
        val compactPhone = resources.configuration.screenWidthDp < 600
        toolbarScroll.visibility = if (fullscreen || compactPhone) View.GONE else View.VISIBLE
        bottomBar.visibility = if (fullscreen) View.GONE else View.VISIBLE
        settingsScroll.visibility = View.GONE
        progressBar.visibility = if (fullscreen) View.GONE else View.VISIBLE
        applyFullscreenSystemUi(fullscreen)
    }

    private fun applyFullscreenSystemUi(enabled: Boolean) {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (enabled) {
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun hideVideoFullscreen() {
        val view = fullscreenView ?: return
        root.removeView(view)
        fullscreenView = null
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        appLayout.visibility = View.VISIBLE
        applyFullscreenSystemUi(false)
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQUEST) {
            val callback = pendingFileCallback
            pendingFileCallback = null
            if (callback != null) {
                val uris = if (resultCode == RESULT_OK && data != null) {
                    val clip = data.clipData
                    if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
                    else data.data?.let { arrayOf(it) }
                } else null
                callback.onReceiveValue(uris)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.isCtrlPressed) {
                if (event.isShiftPressed && event.keyCode == KeyEvent.KEYCODE_T) {
                    showRecentlyClosedTabs()
                    return true
                }
                when (event.keyCode) {
                    KeyEvent.KEYCODE_L -> {
                        addressBar.requestFocus()
                        addressBar.selectAll()
                        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                            .showSoftInput(addressBar, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        return true
                    }
                    KeyEvent.KEYCODE_T -> { openNewTab(NEW_TAB_URL); return true }
                    KeyEvent.KEYCODE_W -> { if (tabs.size > 1) closeCurrentTab(); return true }
                    KeyEvent.KEYCODE_R -> { currentWebView?.reload(); return true }
                    KeyEvent.KEYCODE_F -> { showFindDialog(); return true }
                    KeyEvent.KEYCODE_D -> { addBookmark(); return true }
                    KeyEvent.KEYCODE_G -> {
                        currentWebView?.findNext(!event.isShiftPressed)
                        return true
                    }
                    KeyEvent.KEYCODE_P -> { printCurrentPage(); return true }
                    KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS -> {
                        adjustTextZoom(10); return true
                    }
                    KeyEvent.KEYCODE_MINUS -> { adjustTextZoom(-10); return true }
                    KeyEvent.KEYCODE_0 -> { resetTextZoom(); return true }
                }
            }
            if (event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                currentWebView?.let { if (it.canGoBack()) it.goBack() }
                return true
            }
            if (event.isAltPressed && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                currentWebView?.let { if (it.canGoForward()) it.goForward() }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (fullscreenView != null) { hideVideoFullscreen(); return }
        if (fullscreen) {
            fullscreen = false
            updateLayoutForOrientation(resources.configuration.orientation)
            progressBar.visibility = View.GONE
            applyFullscreenSystemUi(false)
            return
        }
        val view = currentWebView
        if (view?.canGoBack() == true) view.goBack()
        else if (tabs.size > 1) closeCurrentTab()
        else super.onBackPressed()
    }

    override fun onStart() {
        super.onStart()
        stopService(Intent(this, BackgroundPlaybackService::class.java))
    }

    override fun onResume() {
        super.onResume()
        currentWebView?.resumeTimers()
        tabs.forEach { it.webView.onResume() }
    }

    override fun onPause() {
        if (!backgroundPlaybackEnabled) {
            tabs.forEach { it.webView.onPause() }
            currentWebView?.pauseTimers()
        }
        super.onPause()
    }

    override fun onStop() {
        saveSession()
        super.onStop()
        if (backgroundPlaybackEnabled) startBackgroundPlaybackService()
    }

    override fun onDestroy() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        if (::webContainer.isInitialized) webContainer.removeAllViews()
        tabs.forEach {
            it.webView.stopLoading()
            (it.webView.parent as? ViewGroup)?.removeView(it.webView)
            it.webView.destroy()
        }
        tabs.clear()
        super.onDestroy()
    }
}
