package com.joanguisado.obert.web

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import com.joanguisado.obert.ObertApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class PaywallStatus { NONE, DETECTED, WORKING, UNLOCKED, FAILED }

/**
 * Native side of the paywall engine (the same unlock.js / detector.js as the Chrome extension).
 * Pages talk to it through addWebMessageListener("obertBridge"); every request is checked against
 * the origin of the page that sent it, so a website can't use it to fetch other sites.
 */
class PaywallBridge(private val context: Context, private val tabs: TabManager) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val script: String by lazy {
        fun asset(name: String) = context.assets.open("js/$name").bufferedReader().readText()
        val engine = listOf("Readability.js", "unlock.js", "detector.js").joinToString("\n;\n") { asset(it) }
        asset("shim.js").replace("/*ENGINE*/", engine)
    }

    fun onMessage(tab: BrowserTab, message: WebMessageCompat, sourceOrigin: Uri, isMainFrame: Boolean, reply: JavaScriptReplyProxy) {
        if (!isMainFrame) return
        val raw = message.data ?: return
        val req = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val id = req.optInt("id")
        val msg = req.optJSONObject("msg") ?: return
        fun respond(result: Any?) {
            runCatching { reply.postMessage(JSONObject().put("id", id).put("result", result ?: JSONObject.NULL).toString()) }
        }
        scope.launch { respond(handle(tab, msg, sourceOrigin)) }
    }

    private suspend fun handle(tab: BrowserTab, msg: JSONObject, origin: Uri): Any? {
        val s = ObertApp.settings
        return when (msg.optString("type")) {
            "GET_SETTINGS" -> JSONObject()
                .put("mode", s.paywallMode.name.lowercase()).put("countdown", s.countdown)
                .put("cleanFetch", s.cleanFetch).put("cleanReload", s.cleanReload)

            "PAYWALL_DETECTED" -> {
                tab.paywall = PaywallStatus.DETECTED
                val mode = if (s.isExcluded(tab.url)) "off" else s.paywallMode.name.lowercase()
                JSONObject().put("mode", mode).put("countdown", s.countdown)
            }

            "CLEAN_FETCH" -> {
                val url = msg.optString("url")
                if (!sameOrigin(url, origin)) return JSONObject().put("ok", false)
                tab.paywall = PaywallStatus.WORKING
                val r = withContext(Dispatchers.IO) {
                    Net.get(url, tab.mobileUserAgent, "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                } ?: return JSONObject().put("ok", false)
                if (!r.mime.contains("html") && !r.mime.contains("xml")) return JSONObject().put("ok", false)
                val html = r.text()
                JSONObject().put("ok", r.status < 400 || html.length > 2000).put("status", r.status)
                    .put("url", r.finalUrl).put("html", html)
            }

            "FETCH_DATAURL" -> {
                val url = msg.optString("url")
                val host = runCatching { Uri.parse(url).host }.getOrNull()
                if (!url.startsWith("http")) return JSONObject().put("ok", false)
                val r = withContext(Dispatchers.IO) {
                    if (!Net.isPublicHost(host)) null else Net.get(url, tab.mobileUserAgent, "image/*", 4_000_000)
                }
                if (r == null || !r.mime.startsWith("image/")) JSONObject().put("ok", false)
                else JSONObject().put("ok", true).put("dataUrl", Net.dataUrl(r))
            }

            "CLEAN_RELOAD" -> {
                val url = msg.optString("url")
                if (!sameOrigin(url, origin)) return JSONObject().put("ok", false)
                tab.startCleanReload(url, msg.optInt("prevLen"))
                JSONObject().put("ok", true)
            }

            "GET_FLAGS" -> {
                val c = tab.cleanMode
                if (c != null && c.url == msg.optString("url") && System.currentTimeMillis() - c.at < 60_000)
                    JSONObject().put("cleanReload", true).put("prevLen", c.prevLen)
                else JSONObject().put("cleanReload", false)
            }

            "CLEAN_DONE" -> { tab.finishCleanReload(); JSONObject().put("ok", true) }

            "UNLOCK_RESULT" -> {
                tab.paywall = if (msg.optBoolean("ok")) PaywallStatus.UNLOCKED else PaywallStatus.FAILED
                JSONObject().put("ok", true)
            }

            "SAVE_FILE" -> {
                val name = msg.optString("name").replace(Regex("[^\\w.-]"), "_").ifBlank { "article.html" }
                val html = msg.optString("html")
                if (html.length > 15_000_000) return JSONObject().put("ok", false)
                val ok = withContext(Dispatchers.IO) { saveToDownloads(name, html.toByteArray(), "text/html") }
                tabs.toast(if (ok) "Saved to Downloads: $name" else "Couldn’t save the snapshot")
                JSONObject().put("ok", ok)
            }

            else -> JSONObject()
        }
    }

    private fun sameOrigin(url: String, origin: Uri): Boolean {
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        fun port(x: Uri) = if (x.port != -1) x.port else if (x.scheme == "https") 443 else 80
        return u.scheme == origin.scheme && u.host.equals(origin.host, ignoreCase = true) && port(u) == port(origin)
    }

    fun saveToDownloads(name: String, bytes: ByteArray, mime: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Obert")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
            ObertApp.downloads.add(com.joanguisado.obert.data.DownloadRecord(-1, name, mime, System.currentTimeMillis(), uri.toString()))
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "")
            dir.mkdirs()
            val f = File(dir, name)
            f.writeBytes(bytes)
            ObertApp.downloads.add(com.joanguisado.obert.data.DownloadRecord(-1, name, mime, System.currentTimeMillis(), Uri.fromFile(f).toString()))
        }
        true
    }.getOrDefault(false)
}
