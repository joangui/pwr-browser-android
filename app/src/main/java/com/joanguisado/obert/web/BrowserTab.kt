package com.joanguisado.obert.web

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.joanguisado.obert.ObertApp
import com.joanguisado.obert.data.NetscapeBookmarks
import com.joanguisado.obert.data.UrlInput
import java.io.ByteArrayInputStream
import java.util.UUID

class CleanMode(val url: String, val host: String, val at: Long, val prevLen: Int)

@SuppressLint("SetJavaScriptEnabled")
class BrowserTab(private val manager: TabManager, val isPrivate: Boolean, var openerId: String? = null) {
    val id: String = UUID.randomUUID().toString()
    val webView: WebView

    var title by mutableStateOf("")
    var url by mutableStateOf<String?>(null)
    var progress by mutableIntStateOf(0)
    var isLoading by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var favicon by mutableStateOf<Bitmap?>(null)
    var thumbnail by mutableStateOf<Bitmap?>(null)
    var paywall by mutableStateOf(PaywallStatus.NONE)
    var desktopMode by mutableStateOf(false)
    var showsStartPage by mutableStateOf(true)
    var blockedCount by mutableIntStateOf(0)
    var findResult by mutableStateOf(0 to 0)

    @Volatile var cleanMode: CleanMode? = null
    @Volatile private var pageHost: String? = null
    private val main = Handler(Looper.getMainLooper())

    val mobileUserAgent: String get() = manager.userAgents.first

    init {
        val ctx = manager.activity
        webView = WebView(ctx)
        if (isPrivate) manager.applyPrivateProfile(webView)
        configure()
    }

    private fun configure() {
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.mediaPlaybackRequiresUserGesture = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.safeBrowsingEnabled = true
        s.textZoom = ObertApp.settings.textZoom
        s.userAgentString = manager.userAgents.first
        if (isPrivate) s.cacheMode = WebSettings.LOAD_NO_CACHE

        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            // Don't announce the app package in X-Requested-With: Google sign-in works like in Chrome.
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, ObertApp.settings.webDarkMode)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(webView, "obertBridge", setOf("*")) { _, message, origin, isMainFrame, reply ->
                manager.bridge.onMessage(this, message, origin, isMainFrame, reply)
            }
        }

        webView.webViewClient = Client()
        webView.webChromeClient = Chrome()
        webView.setDownloadListener { dlUrl, ua, disposition, mime, _ -> manager.download(this, dlUrl, ua, disposition, mime) }
        webView.setFindListener { active, count, _ -> findResult = (if (count == 0) 0 else active + 1) to count }
        webView.setOnLongClickListener { onLongPress() }
        webView.isVerticalScrollBarEnabled = true
    }

    // ---------------------------------------------------------------- actions
    val displayTitle: String
        get() = when {
            showsStartPage && url == null -> if (isPrivate) "Private tab" else "New tab"
            title.isNotBlank() -> title
            else -> UrlInput.display(url)
        }

    fun load(u: String) {
        showsStartPage = false
        url = u
        webView.loadUrl(u)
    }

    fun submit(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        load(UrlInput.resolve(t, ObertApp.settings.searchEngine))
    }

    fun reload() { if (url != null) webView.reload() }
    fun stop() = webView.stopLoading()
    fun goBack() { if (webView.canGoBack()) webView.goBack() }
    fun goForward() { if (webView.canGoForward()) webView.goForward() }

    fun toggleDesktop() {
        desktopMode = !desktopMode
        webView.settings.userAgentString = if (desktopMode) manager.userAgents.second else manager.userAgents.first
        webView.settings.loadWithOverviewMode = true
        webView.reload()
    }

    fun applySettings() {
        webView.settings.textZoom = ObertApp.settings.textZoom
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, ObertApp.settings.webDarkMode)
        }
    }

    fun translate() {
        val u = url ?: return
        val lang = java.util.Locale.getDefault().language.ifBlank { "en" }
        load("https://translate.google.com/translate?sl=auto&tl=$lang&u=" + Uri.encode(u))
    }

    fun find(q: String) = webView.findAllAsync(q)
    fun findNext(forward: Boolean) = webView.findNext(forward)
    fun clearFind() { webView.clearMatches(); findResult = 0 to 0 }

    fun dispatch(json: String) {
        webView.evaluateJavascript("window.__obertDispatch && window.__obertDispatch($json)", null)
    }
    fun unlockPaywall() { paywall = PaywallStatus.WORKING; dispatch("{\"type\":\"UNLOCK_NOW\"}") }
    fun readerView() = dispatch("{\"type\":\"UNLOCK_NOW\",\"reader\":true}")

    fun startCleanReload(target: String, prevLen: Int) {
        val host = Uri.parse(target).host ?: return
        paywall = PaywallStatus.WORKING
        cleanMode = CleanMode(target, host.lowercase(), System.currentTimeMillis(), prevLen)
        webView.reload()
    }

    fun finishCleanReload() {
        main.postDelayed({ cleanMode = null }, 15_000)
    }

    fun captureThumbnail() {
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0 || showsStartPage) return
        runCatching {
            val scale = 0.4f
            val bmp = Bitmap.createBitmap((w * scale).toInt(), (h * scale).toInt(), Bitmap.Config.RGB_565)
            val c = Canvas(bmp)
            c.scale(scale, scale)
            c.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
            webView.draw(c)
            thumbnail = bmp
        }
    }

    fun destroy() {
        webView.stopLoading()
        webView.webChromeClient = null
        (webView.parent as? android.view.ViewGroup)?.removeView(webView)
        webView.destroy()
    }

    private fun updateNav() {
        canGoBack = webView.canGoBack()
        canGoForward = webView.canGoForward()
    }

    private fun onLongPress(): Boolean {
        val r = webView.hitTestResult
        return when (r.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> { manager.showLinkMenu(this, r.extra, null); true }
            WebView.HitTestResult.IMAGE_TYPE -> { manager.showLinkMenu(this, null, r.extra); true }
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val image = r.extra
                val handler = Handler(Looper.getMainLooper()) { m: Message ->
                    manager.showLinkMenu(this, m.data.getString("url"), image); true
                }
                webView.requestFocusNodeHref(handler.obtainMessage())
                true
            }
            else -> false
        }
    }

    private fun errorPage(description: String, failing: String) {
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>body{font:16px system-ui,sans-serif;margin:0;min-height:90vh;display:flex;align-items:center;justify-content:center;
            text-align:center;padding:24px;background:#faf8f5;color:#1d1b20}@media(prefers-color-scheme:dark){body{background:#141218;color:#e6e0e9}}
            h1{font-size:20px;margin:.5em 0}p{color:#79747e;word-break:break-word}a{display:inline-block;margin-top:16px;padding:10px 22px;
            border-radius:20px;background:#c2410c;color:#fff;text-decoration:none;font-weight:600}</style></head>
            <body><div><div style="font-size:44px">⚠︎</div><h1>This site can’t be reached</h1>
            <p>${NetscapeBookmarks.escape(description)}</p><p>${NetscapeBookmarks.escape(failing)}</p>
            <a href="${NetscapeBookmarks.escape(failing)}">Try again</a></div></body></html>
        """.trimIndent()
        webView.loadDataWithBaseURL(failing, html, "text/html", "utf-8", failing)
    }

    // ---------------------------------------------------------------- WebViewClient
    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            return when (u.scheme?.lowercase()) {
                "http", "https", "about", "data", "javascript", "blob" -> false
                "intent" -> {
                    runCatching {
                        val intent = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME)
                        intent.addCategory(Intent.CATEGORY_BROWSABLE)
                        intent.component = null
                        intent.selector = null
                        try { manager.activity.startActivity(intent) } catch (_: ActivityNotFoundException) {
                            intent.getStringExtra("browser_fallback_url")?.let { view.loadUrl(it) }
                        }
                    }
                    true
                }
                else -> {
                    runCatching { manager.activity.startActivity(Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)) }
                        .onFailure { manager.toast("No app can open this link") }
                    true
                }
            }
        }

        override fun onPageStarted(view: WebView, u: String?, icon: Bitmap?) {
            isLoading = true
            showsStartPage = false
            url = u
            favicon = icon
            blockedCount = 0
            pageHost = u?.let { Uri.parse(it).host?.lowercase() }
            if (cleanMode == null) paywall = PaywallStatus.NONE
            updateNav()
        }

        override fun onPageFinished(view: WebView, u: String?) {
            isLoading = false
            manager.stopRefreshing(this@BrowserTab)
            updateNav()
            if (u != null && UrlInput.isWeb(u)) {
                view.evaluateJavascript(manager.bridge.script, null)
                if (ObertApp.settings.blockAds) view.evaluateJavascript(manager.adBlocker.cosmeticScript, null)
                if (!isPrivate) ObertApp.history.record(u, view.title ?: "")
            }
            manager.saveSession()
        }

        override fun doUpdateVisitedHistory(view: WebView, u: String?, isReload: Boolean) {
            if (u != null && !u.startsWith("data:")) url = u
            updateNav()
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val host = request.url.host?.lowercase()
            val clean = cleanMode
            if (clean != null) {
                if (AdBlocker.isPaywallVendor(host)) return empty()
                if (request.isForMainFrame && request.method == "GET" && host == clean.host) {
                    // The "clean reload": fetch the page ourselves without cookies.
                    val r = Net.get(request.url.toString(), mobileUserAgent, request.requestHeaders["Accept"] ?: "text/html")
                    if (r != null && r.status < 400) {
                        return WebResourceResponse(r.mime.ifEmpty { "text/html" }, r.charset.name(), r.status, "OK",
                            mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(r.body))
                    }
                }
            }
            if (!request.isForMainFrame && ObertApp.settings.blockAds && manager.adBlocker.isBlocked(host, pageHost)) {
                main.post { blockedCount++ }
                return empty()
            }
            return null
        }

        private fun empty() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val code = error.errorCode
            if (code == ERROR_UNSUPPORTED_SCHEME) return
            errorPage(error.description?.toString() ?: "Error $code", request.url.toString())
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            manager.toast("Blocked: the site’s security certificate isn’t valid")
        }

        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            main.post { manager.recover(this@BrowserTab) }
            return true
        }
    }

    // ---------------------------------------------------------------- WebChromeClient
    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }

        override fun onReceivedTitle(view: WebView, t: String?) {
            title = t ?: ""
            val u = view.url
            if (!isPrivate && u != null && !t.isNullOrBlank()) ObertApp.history.updateTitle(u, t)
        }

        override fun onReceivedIcon(view: WebView, icon: Bitmap?) { favicon = icon }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false
            val tab = manager.openTab(null, isPrivate = isPrivate, select = true, opener = this@BrowserTab)
            tab.showsStartPage = false
            (resultMsg.obj as WebView.WebViewTransport).webView = tab.webView
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) { manager.close(this@BrowserTab) }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean =
            manager.activity.chooseFile(callback, params)

        override fun onPermissionRequest(request: PermissionRequest) { manager.askPermission(request) }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            manager.askLocation(origin, callback)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) { manager.enterFullscreen(view, callback) }
        override fun onHideCustomView() { manager.exitFullscreen() }
    }
}
