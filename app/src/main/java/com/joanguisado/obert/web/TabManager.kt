package com.joanguisado.obert.web

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.joanguisado.obert.MainActivity
import com.joanguisado.obert.ObertApp
import com.joanguisado.obert.data.DownloadRecord

class LinkMenu(val tab: BrowserTab, val link: String?, val image: String?)
class FullscreenState(val view: View, val callback: WebChromeClient.CustomViewCallback)
sealed class SiteAsk(val origin: String) {
    class Media(origin: String, val request: PermissionRequest, val label: String) : SiteAsk(origin)
    class Location(origin: String, val callback: GeolocationPermissions.Callback) : SiteAsk(origin)
}

class TabManager(val activity: MainActivity) {
    val tabs = mutableStateListOf<BrowserTab>()
    val privateTabs = mutableStateListOf<BrowserTab>()
    var selectedId by mutableStateOf<String?>(null)
    var linkMenu by mutableStateOf<LinkMenu?>(null)
    var fullscreen by mutableStateOf<FullscreenState?>(null)
    var siteAsk by mutableStateOf<SiteAsk?>(null)

    val bridge = PaywallBridge(activity.applicationContext, this)
    val adBlocker = AdBlocker(activity.applicationContext)
    val userAgents: Pair<String, String> = Net.userAgents(activity)
    val refreshers = HashMap<String, SwipeRefreshLayout>()

    val privateProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    val selected: BrowserTab? get() = tabs.firstOrNull { it.id == selectedId } ?: privateTabs.firstOrNull { it.id == selectedId }
    val isPrivateMode get() = selected?.isPrivate == true
    val allTabs: List<BrowserTab> get() = tabs + privateTabs

    fun applyPrivateProfile(webView: WebView) {
        if (!privateProfileSupported) return
        runCatching {
            ProfileStore.getInstance().getOrCreateProfile(PRIVATE_PROFILE)
            WebViewCompat.setProfile(webView, PRIVATE_PROFILE)
        }
    }

    fun openTab(url: String? = null, isPrivate: Boolean = false, select: Boolean = true, opener: BrowserTab? = null): BrowserTab {
        val tab = BrowserTab(this, isPrivate, opener?.id)
        if (isPrivate) privateTabs.add(tab)
        else {
            val cur = selected
            val i = if (cur != null && !cur.isPrivate) tabs.indexOfFirst { it.id == cur.id } else -1
            if (i >= 0) tabs.add(i + 1, tab) else tabs.add(tab)
        }
        if (url != null) tab.load(url)
        if (select) selectedId = tab.id
        saveSession()
        return tab
    }

    fun select(tab: BrowserTab) { selectedId = tab.id }

    fun close(tab: BrowserTab) {
        val list = if (tab.isPrivate) privateTabs else tabs
        val i = list.indexOfFirst { it.id == tab.id }
        if (i < 0) return
        list.removeAt(i)
        refreshers.remove(tab.id)
        tab.destroy()
        if (selectedId == tab.id) {
            val opener = allTabs.firstOrNull { it.id == tab.openerId }
            selectedId = when {
                opener != null -> opener.id
                list.isNotEmpty() -> list[minOf(i, list.size - 1)].id
                tab.isPrivate && tabs.isNotEmpty() -> tabs.last().id
                else -> null
            }
        }
        if (tab.isPrivate && privateTabs.isEmpty()) dropPrivateProfile()
        if (tabs.isEmpty() && selected == null) openTab()
        saveSession()
    }

    fun closeAll(isPrivate: Boolean) {
        val list = if (isPrivate) privateTabs else tabs
        list.toList().forEach { refreshers.remove(it.id); it.destroy() }
        list.clear()
        if (isPrivate) dropPrivateProfile()
        if (selected == null) {
            if (tabs.isNotEmpty()) selectedId = tabs.last().id else openTab()
        }
        saveSession()
    }

    private fun dropPrivateProfile() {
        if (!privateProfileSupported) return
        runCatching { ProfileStore.getInstance().deleteProfile(PRIVATE_PROFILE) }
    }

    fun recover(tab: BrowserTab) {
        val u = tab.url
        val wasSelected = selectedId == tab.id
        val fresh = openTab(u, tab.isPrivate, select = wasSelected)
        close(tab)
        if (wasSelected) selectedId = fresh.id
    }

    fun stopRefreshing(tab: BrowserTab) { refreshers[tab.id]?.isRefreshing = false }

    fun applySettingsToAll() = allTabs.forEach { it.applySettings() }

    fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- incoming links
    fun handleIntent(intent: Intent?) {
        intent ?: return
        val target: String? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra("query")?.let { com.joanguisado.obert.data.UrlInput.resolve(it, ObertApp.settings.searchEngine) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                Regex("https?://\\S+").find(text)?.value ?: com.joanguisado.obert.data.UrlInput.resolve(text, ObertApp.settings.searchEngine)
            }
            else -> intent.getStringExtra("openUrl")
        }
        if (target != null) {
            val cur = selected
            if (cur != null && cur.showsStartPage && cur.url == null && !cur.isPrivate) cur.load(target) else openTab(target)
        }
    }

    // ---------------------------------------------------------------- session
    fun saveSession() {
        val urls = tabs.mapNotNull { it.url?.takeIf { u -> u.startsWith("http") } }
        ObertApp.settings.sessionUrls = urls
        ObertApp.settings.sessionIndex = tabs.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    }

    fun restoreSession() {
        if (ObertApp.settings.restoreTabs) {
            ObertApp.settings.sessionUrls.take(30).forEach { u ->
                val t = BrowserTab(this, false)
                t.load(u)
                tabs.add(t)
            }
            val i = ObertApp.settings.sessionIndex
            selectedId = tabs.getOrNull(i)?.id ?: tabs.lastOrNull()?.id
        }
        if (tabs.isEmpty()) openTab()
    }

    // ---------------------------------------------------------------- menus / permissions / fullscreen
    fun showLinkMenu(tab: BrowserTab, link: String?, image: String?) {
        if (link == null && image == null) return
        linkMenu = LinkMenu(tab, link, image)
    }

    fun askPermission(request: PermissionRequest) {
        val wanted = request.resources.filter {
            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
        }
        if (wanted.isEmpty()) { request.deny(); return }
        val label = when {
            wanted.size == 2 -> "use your camera and microphone"
            wanted[0] == PermissionRequest.RESOURCE_VIDEO_CAPTURE -> "use your camera"
            else -> "use your microphone"
        }
        siteAsk = SiteAsk.Media(request.origin.host ?: request.origin.toString(), request, label)
    }

    fun askLocation(origin: String, callback: GeolocationPermissions.Callback) {
        siteAsk = SiteAsk.Location(Uri.parse(origin).host ?: origin, callback)
    }

    fun answerSiteAsk(allow: Boolean) {
        val ask = siteAsk ?: return
        siteAsk = null
        when (ask) {
            is SiteAsk.Media -> {
                if (!allow) { ask.request.deny(); return }
                val res = ask.request.resources.filter {
                    it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                }
                val perms = res.map { if (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO }
                activity.requestPermissions(perms) { granted ->
                    if (granted) ask.request.grant(res.toTypedArray()) else ask.request.deny()
                }
            }
            is SiteAsk.Location -> {
                if (!allow) { ask.callback.invoke(ask.origin, false, false); return }
                activity.requestPermissions(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { granted ->
                    ask.callback.invoke(ask.origin, granted, false)
                }
            }
        }
    }

    fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        fullscreen?.callback?.onCustomViewHidden()
        fullscreen = FullscreenState(view, callback)
    }

    fun exitFullscreen() {
        val f = fullscreen ?: return
        fullscreen = null
        f.callback.onCustomViewHidden()
    }

    // ---------------------------------------------------------------- downloads
    fun download(tab: BrowserTab, url: String, userAgent: String?, disposition: String?, mime: String?) {
        when {
            url.startsWith("data:") -> {
                val ok = runCatching {
                    val meta = url.substringAfter("data:").substringBefore(",")
                    val payload = url.substringAfter(",")
                    val bytes = if (meta.endsWith(";base64")) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
                    val m = meta.substringBefore(";").ifBlank { "application/octet-stream" }
                    val name = URLUtil.guessFileName(null, null, m)
                    bridge.saveToDownloads(name, bytes, m)
                }.getOrDefault(false)
                toast(if (ok) "Saved to Downloads" else "Download failed")
            }
            url.startsWith("http") -> runCatching {
                val name = URLUtil.guessFileName(url, disposition, mime)
                val req = DownloadManager.Request(Uri.parse(url)).apply {
                    setTitle(name)
                    setMimeType(mime)
                    addRequestHeader("User-Agent", userAgent ?: tab.mobileUserAgent)
                    if (!tab.isPrivate) CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                    tab.url?.let { addRequestHeader("Referer", it) }
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                }
                val dm = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val id = dm.enqueue(req)
                ObertApp.downloads.add(DownloadRecord(id, name, mime, System.currentTimeMillis()))
                toast("Downloading $name…")
            }.onFailure { toast("Download failed: ${it.message}") }
            else -> toast("This file can’t be downloaded")
        }
    }

    companion object { const val PRIVATE_PROFILE = "obert-private" }
}
