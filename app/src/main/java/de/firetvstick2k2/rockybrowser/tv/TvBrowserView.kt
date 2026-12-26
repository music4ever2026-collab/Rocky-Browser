package de.firetvstick2k2.rockybrowser.tv

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.http.SslError
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

class TvBrowserView(
    private val activity: Activity,
    private val exit: () -> Unit,
    private val requestDownload: (String, String?, String?, Long) -> Unit,
    private val showDownloads: () -> Unit,
    private val settings: () -> Unit
) : FrameLayout(activity) {

    private val prefs = activity.getSharedPreferences("browser_settings", Context.MODE_PRIVATE)
    private var allowPresetExceptions = prefs.getBoolean("preset_ssl_exception", true)
    private val normal = TvUi.col(activity)
    private val toolbar = TvUi.col(activity)
    private val viewport = FrameLayout(activity)
    private val home = TvUi.col(activity).apply { gravity = Gravity.CENTER; setPadding(TvUi.dp(activity, 24), 0, TvUi.dp(activity, 24), 0) }
    private val homeScroll = ScrollView(activity).apply { isFillViewport = true; addView(home, android.widget.FrameLayout.LayoutParams(-1, -2)) }
    private val address = EditText(activity).apply { isSingleLine = true; textSize = 20f; imeOptions = EditorInfo.IME_ACTION_GO; hint = "https://…" }
    private val status = TvUi.label(activity, "", 15f, TvUi.soft)
    private val certButton = TvUi.button(activity, "") { toggleCertificateException() }
    private val pointer = Cursor(activity)
    private var web: WebView? = null
    private var activeAddress: String? = null
    private var pageVisible = false
    private var fullscreen = false
    private var mouseMode = false
    private var custom: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    init {
        setBackgroundColor(TvUi.black)
        normal.setPadding(TvUi.dp(activity, 18), TvUi.dp(activity, 12), TvUi.dp(activity, 18), TvUi.dp(activity, 12))
        addView(normal, LayoutParams(-1, -1))
        toolbar.addView(TvUi.heading(activity, "Rocky Browser"))
        val actions = TvUi.row(activity)
        listOf(
            TvUi.button(activity, "TV") { exit() },
            TvUi.button(activity, "‹") { web?.takeIf { it.canGoBack() }?.goBack() ?: showHome() },
            TvUi.button(activity, "›") { web?.takeIf { it.canGoForward() }?.goForward() },
            TvUi.button(activity, "Favoriten") { showHome() },
            TvUi.button(activity, "Vollbild") { if (pageVisible) setBrowserFullscreen(!fullscreen) },
            TvUi.button(activity, "Mausmodus") { if (pageVisible) setMouse(!mouseMode) },
            TvUi.button(activity, "Download") { requestDirectDownload() },
            TvUi.button(activity, "Downloads") { showDownloads() },
            TvUi.button(activity, "Einstellungen") { settings() },
            certButton
        ).forEach { TvUi.addAction(actions, it) }
        toolbar.addView(TvUi.scrollRow(activity, actions))
        val bar = TvUi.row(activity)
        bar.addView(address, LinearLayout.LayoutParams(0, -2, 1f))
        TvUi.addAction(bar, TvUi.button(activity, "Öffnen") { go(address.text.toString()) })
        toolbar.addView(bar)
        toolbar.addView(status)
        address.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO) { go(address.text.toString()); true } else false
        }
        normal.addView(toolbar)
        normal.addView(viewport, LinearLayout.LayoutParams(-1, 0, 1f))
        viewport.addView(homeScroll, LayoutParams(-1, -1))
        val title = TvUi.heading(activity, "Streaming-Favoriten"); home.addView(title)
        BrowserPolicy.favorites.forEach { (name, url) ->
            val favorite = TvUi.button(activity, name) { go(url) }
            home.addView(favorite, LinearLayout.LayoutParams(TvUi.dp(activity, 290), -2).apply { topMargin = TvUi.dp(activity, 6) })
        }
        viewport.addView(pointer, LayoutParams(-1, -1)); pointer.visibility = GONE
        updateCertificateText()
        showHome()
    }

    private fun updateCertificateText() {
        certButton.text = if (allowPresetExceptions) "Zertifikat: Ausnahme an" else "Zertifikat: Prüfung an"
        status.text = if (allowPresetExceptions) "⚠ Zertifikatsausnahme nur für huhu.to, oha.to und geil.to. Keine Passwörter auf unsicheren Seiten eingeben."
                      else "Zertifikatsprüfung aktiv."
    }
    fun toggleCertificateException() {
        allowPresetExceptions = !allowPresetExceptions
        prefs.edit().putBoolean("preset_ssl_exception", allowPresetExceptions).apply()
        web?.clearSslPreferences()
        updateCertificateText()
        if (pageVisible) web?.reload()
    }
    fun certificateExceptionEnabled() = allowPresetExceptions

    private fun ensureWeb(): WebView? {
        web?.let { return it }
        return try {
            val view = WebView(activity)
            view.setBackgroundColor(Color.BLACK)
            view.isFocusable = true; view.isFocusableInTouchMode = true
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.allowFileAccess = false
            view.settings.allowContentAccess = false
            view.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            view.settings.setSupportMultipleWindows(false)
            view.settings.javaScriptCanOpenWindowsAutomatically = false
            view.settings.mediaPlaybackRequiresUserGesture = true
            view.settings.useWideViewPort = true
            view.settings.loadWithOverviewMode = true
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url.toString()
                    if (url == "about:blank") return false
                    val valid = PlaylistCore.uri(url, stream = false) ?: return true
                    if (request.isForMainFrame) activeAddress = valid
                    return false
                }
                override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    activeAddress = url
                    if (pageVisible && url != "about:blank") address.setText(url)
                    updateCertificateText()
                }
                override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                    if (BrowserPolicy.allowCertificateException(allowPresetExceptions, activeAddress, error.url)) {
                        status.text = "⚠ Zertifikatsausnahme auf dieser Seite aktiv."
                        handler.proceed()
                    } else {
                        handler.cancel()
                        status.text = "Unsicheres Zertifikat. Verbindung wurde abgebrochen."
                    }
                }
                override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) status.text = "Seite nicht erreichbar."
                }
                override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) status.text = "Serverantwort HTTP ${response.statusCode}"
                }
            }
            view.webChromeClient = object : WebChromeClient() {
                override fun onShowCustomView(v: View, callback: CustomViewCallback) {
                    if (custom != null) { callback.onCustomViewHidden(); return }
                    setMouse(false); custom = v; customCallback = callback
                    normal.visibility = GONE; (v.parent as? ViewGroup)?.removeView(v); addView(v, LayoutParams(-1, -1)); v.requestFocus()
                    activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                override fun onHideCustomView() { leaveCustom() }
            }
            view.setDownloadListener { url, _, disposition, mime, size -> requestDownload(url, mime, disposition, size) }
            viewport.addView(view, 0, LayoutParams(-1, -1)); view.visibility = GONE; web = view
            view
        } catch (_: Exception) {
            status.text = "Android-WebView ist auf diesem Gerät nicht verfügbar."
            null
        }
    }

    fun go(raw: String) {
        val url = PlaylistCore.webAddress(raw)
        if (url == null) { status.text = "Bitte eine gültige HTTP- oder HTTPS-Adresse eingeben."; return }
        val view = ensureWeb() ?: return
        leaveCustom(); pageVisible = true; homeScroll.visibility = GONE; view.visibility = VISIBLE
        activeAddress = url; address.setText(url); updateCertificateText()
        view.loadUrl(url); view.requestFocus()
    }
    private fun requestDirectDownload() {
        val input = EditText(activity).apply { hint = "https://…/datei.apk"; isSingleLine = true; setText(address.text.toString()) }
        android.app.AlertDialog.Builder(activity).setTitle("Download-Link").setView(input)
            .setPositiveButton("Download prüfen") { _, _ ->
                val url = PlaylistCore.uri(input.text.toString(), stream = false)
                if (url == null) status.text = "Ungültiger Download-Link."
                else requestDownload(url, null, null, -1)
            }.setNegativeButton("Abbrechen", null).show()
    }

    private fun leaveCustom() {
        val v = custom ?: return
        custom = null; removeView(v); normal.visibility = VISIBLE
        val callback = customCallback; customCallback = null
        runCatching { callback?.onCustomViewHidden() }
        activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        web?.requestFocus()
    }

    fun showHome() {
        leaveCustom(); setMouse(false); setBrowserFullscreen(false); pageVisible = false
        web?.let { it.stopLoading(); it.loadUrl("about:blank"); it.visibility = GONE }
        homeScroll.visibility = VISIBLE; address.setText(""); updateCertificateText()
        home.getChildAt(1)?.requestFocus()
    }
    private fun setBrowserFullscreen(enabled: Boolean) {
        fullscreen = enabled; toolbar.visibility = if (enabled) GONE else VISIBLE
        val padding = if (enabled) 0 else TvUi.dp(activity, 18)
        normal.setPadding(padding, if (enabled) 0 else TvUi.dp(activity, 12), padding, if (enabled) 0 else TvUi.dp(activity, 12))
        if (enabled) { web?.requestFocus(); setMouse(true) }
    }
    private fun setMouse(enabled: Boolean) {
        mouseMode = enabled && pageVisible && custom == null
        pointer.visibility = if (mouseMode) VISIBLE else GONE
        if (mouseMode) { viewport.bringChildToFront(pointer); web?.requestFocus(); pointer.center() }
    }
    fun handleBack(): Boolean {
        if (custom != null) { leaveCustom(); return true }
        if (mouseMode) { setMouse(false); address.requestFocus(); return true }
        if (fullscreen) { setBrowserFullscreen(false); address.requestFocus(); return true }
        if (pageVisible) {
            if (web?.canGoBack() == true) web?.goBack() else showHome()
            return true
        }
        exit(); return true
    }

    fun handleRemote(event: KeyEvent): Boolean {
        if (!mouseMode || web == null || custom != null) return false
        val view = web!!
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_BACK) return false
        if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (event.action == KeyEvent.ACTION_UP) {
                val now = SystemClock.uptimeMillis()
                for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val motion = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, pointer.xPos, pointer.yPos, 0)
                    try { view.dispatchTouchEvent(motion) } finally { motion.recycle() }
                }
            }
            return true
        }
        val step = TvUi.dp(activity, 20 + event.repeatCount.coerceAtMost(8) * 3)
        val delta = when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> 0 to -step
            KeyEvent.KEYCODE_DPAD_DOWN -> 0 to step
            KeyEvent.KEYCODE_DPAD_LEFT -> -step to 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> step to 0
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 0 to -view.height / 2
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> 0 to view.height / 2
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            val ny = pointer.yPos + delta.second
            if (ny < 0 || ny > view.height) view.scrollBy(0, delta.second * 3)
            pointer.move(delta.first, delta.second)
        }
        return true
    }
    fun pause() { web?.onPause(); web?.pauseTimers() }
    fun resume() { web?.resumeTimers(); web?.onResume() }
    fun release() {
        leaveCustom()
        web?.let { view ->
            view.resumeTimers(); view.stopLoading(); (view.parent as? ViewGroup)?.removeView(view); view.destroy()
        }
        web = null
    }

    private class Cursor(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var xPos = 0f; private set
        var yPos = 0f; private set
        fun center() { xPos = width / 2f; yPos = height / 2f; invalidate() }
        fun move(dx: Int, dy: Int) {
            xPos = (xPos + dx).coerceIn(0f, (width - 1).coerceAtLeast(0).toFloat())
            yPos = (yPos + dy).coerceIn(0f, (height - 1).coerceAtLeast(0).toFloat()); invalidate()
        }
        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.FILL; paint.color = Color.argb(220, 0, 0, 0)
            canvas.drawCircle(xPos, yPos, TvUi.dp(context, 10).toFloat(), paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = TvUi.dp(context, 3).toFloat(); paint.color = TvUi.soft
            canvas.drawCircle(xPos, yPos, TvUi.dp(context, 8).toFloat(), paint)
            paint.style = Paint.Style.FILL; paint.color = Color.WHITE; canvas.drawCircle(xPos, yPos, 2f, paint)
        }
    }
}
