package com.barmo.vr.browser

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import com.barmo.vr.core.Ui
import com.barmo.vr.windows.WindowContent

/** A browser window built on Android WebView, with desktop-UA toggle and external-browser fallback. */
class BrowserContent(private val ctx: Context, startUrl: String) : WindowContent() {
    private val root = Ui.col(ctx)
    override val view: View get() = root

    private var web: WebView? = null
    private var defaultUa = ""
    private var forceDesktop = false
    private val urlEdit = Ui.edit(ctx, "Search or type a URL")
    private val progress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val status = Ui.label(ctx, "", 20f, 0xFFFFB74D.toInt()).apply { visibility = View.GONE; setPadding(10, 4, 10, 4) }

    init {
        web = try { WebView(ctx) } catch (e: Exception) { null }
        web?.let { configure(it) }

        val bar = Ui.row(ctx).apply { setPadding(6, 4, 6, 4) }
        bar.addView(Ui.button(ctx, "◀", 24f) { web?.takeIf { it.canGoBack() }?.goBack() }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        bar.addView(Ui.button(ctx, "▶", 24f) { web?.takeIf { it.canGoForward() }?.goForward() }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        bar.addView(Ui.button(ctx, "⟳", 24f) { web?.reload() }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        urlEdit.imeOptions = EditorInfo.IME_ACTION_GO
        urlEdit.setOnEditorActionListener { _, actionId, ev ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)
            ) { navigate(urlEdit.text.toString()); true } else false
        }
        bar.addView(urlEdit, Ui.lp(0, 56, 1f, 2))
        bar.addView(Ui.button(ctx, "Go", 24f) { navigate(urlEdit.text.toString()) }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        val uaBtn = Ui.button(ctx, "Mob", 20f) {}
        uaBtn.setOnClickListener {
            forceDesktop = !forceDesktop
            uaBtn.text = if (forceDesktop) "Desk" else "Mob"
            web?.let { w ->
                val cur = w.url ?: return@let
                w.settings.userAgentString = uaFor(Uri.parse(cur).host.orEmpty())
                w.reload()
            }
        }
        bar.addView(uaBtn, Ui.lp(Ui.WRAP, 56, 0f, 2))
        bar.addView(Ui.button(ctx, "✉", 22f) { sendToEmail(web?.url ?: urlEdit.text.toString(), web?.title) }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        bar.addView(Ui.button(ctx, "↗", 24f) { openExternal(web?.url ?: urlEdit.text.toString()) }, Ui.lp(Ui.WRAP, 56, 0f, 2))
        root.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP))
        root.addView(progress, Ui.lp(Ui.MATCH, 8))
        root.addView(status, Ui.lp(Ui.MATCH, Ui.WRAP))

        val w = web
        if (w != null) root.addView(w, Ui.lp(Ui.MATCH, 0, 1f))
        else root.addView(Ui.label(ctx, "WebView is not available on this device. Use ↗ to open links in your browser.", 22f, Ui.MUTED), Ui.lp(Ui.MATCH, 0, 1f))

        val shortcuts = Ui.row(ctx).apply { setPadding(6, 4, 6, 4) }
        for ((name, url) in SHORTCUTS) {
            shortcuts.addView(Ui.button(ctx, name, 22f) { load(url) }, Ui.lp(0, 54, 1f, 2))
        }
        root.addView(shortcuts, Ui.lp(Ui.MATCH, Ui.WRAP))

        load(startUrl)
    }

    private fun configure(w: WebView) {
        w.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        try {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(w, true)
        } catch (_: Exception) {}

        defaultUa = w.settings.userAgentString
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                val scheme = u.scheme ?: ""
                if (scheme == "http" || scheme == "https") {
                    val host = u.host.orEmpty()
                    if (host.contains("accounts.google.com")) {
                        showStatus("Google often blocks sign-in in embedded WebViews. Tap ↗ to sign in via Chrome (cookies aren't shared).")
                    }
                    val desired = uaFor(host)
                    if (view.settings.userAgentString != desired) {
                        view.settings.userAgentString = desired
                        view.loadUrl(u.toString())
                        return true
                    }
                    return false
                }
                try {
                    val i = if (scheme == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME)
                    else Intent(Intent.ACTION_VIEW, u)
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(i)
                } catch (e: Exception) {
                    showStatus("Can't open link: ${u.scheme}")
                }
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                urlEdit.setText(url)
                progress.visibility = View.VISIBLE
                if (!url.contains("accounts.google.com")) status.visibility = View.GONE
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.visibility = View.INVISIBLE
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && error.errorCode != ERROR_HOST_LOOKUP && error.errorCode != -1) {
                    // Ignore aborted sub-navigations during continuous YouTube video playback.
                    if (error.errorCode == ERROR_CONNECT || error.errorCode == ERROR_TIMEOUT) {
                        showStatus("Connection issue (${error.description}). Tap ⟳ to retry or ↗ for browser.")
                    }
                }
            }
        }
        var customView: View? = null
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) onTitle?.invoke(title.take(32))
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                customView?.let { root.removeView(it) }
                customView = view
                w.visibility = View.GONE
                root.addView(view, root.indexOfChild(w), Ui.lp(Ui.MATCH, 0, 1f))
            }

            override fun onHideCustomView() {
                customView?.let { root.removeView(it) }
                customView = null
                w.visibility = View.VISIBLE
            }
        }
    }

    private fun uaFor(host: String) = if (forceDesktop || host.contains("whatsapp.com")) DESKTOP_UA else defaultUa

    private fun showStatus(msg: String) {
        status.text = msg
        status.visibility = View.VISIBLE
    }

    fun navigate(raw: String) {
        val s = raw.trim()
        if (s.isEmpty()) return
        val url = when {
            s.startsWith("http://") || s.startsWith("https://") -> s
            !s.contains(" ") && s.contains(".") -> "https://$s"
            else -> "https://www.google.com/search?q=" + Uri.encode(s)
        }
        load(url)
    }

    private fun load(url: String) {
        val w = web
        if (w == null) { openExternal(url); return }
        status.visibility = View.GONE
        w.settings.userAgentString = uaFor(Uri.parse(url).host.orEmpty())
        w.loadUrl(url)
    }

    private fun sendToEmail(url: String, title: String?) {
        val target = url.ifBlank { "https://m.youtube.com" }
        val subject = title?.takeIf { it.isNotBlank() } ?: "Shared from BARMO VR"
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, "$subject\n$target")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(Intent.createChooser(share, "Send to Gmail / Email").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            openExternal("mailto:?subject=${Uri.encode(subject)}&body=${Uri.encode(target)}")
        }
    }

    private fun openExternal(url: String) {
        if (url.isBlank()) return
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            showStatus("No app can open this link.")
        }
    }

    override fun stateArg(): String = web?.url ?: ""
    override fun onPause() { web?.onPause() }
    override fun onResume() { web?.onResume() }

    override fun onClose() {
        web?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.stopLoading()
            it.destroy()
        }
        web = null
    }

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        private val SHORTCUTS = listOf(
            "▶ YouTube" to "https://m.youtube.com",
            "✉ Gmail" to "https://mail.google.com",
            "Google" to "https://www.google.com",
            "WhatsApp Web" to "https://web.whatsapp.com",
            "Instagram" to "https://www.instagram.com",
        )
    }
}
