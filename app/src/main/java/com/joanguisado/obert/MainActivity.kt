package com.joanguisado.obert

import android.app.Application
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.joanguisado.obert.data.BookmarkStore
import com.joanguisado.obert.data.DownloadLog
import com.joanguisado.obert.data.HistoryStore
import com.joanguisado.obert.data.NetscapeBookmarks
import com.joanguisado.obert.data.Settings
import com.joanguisado.obert.ui.BrowserRoot
import com.joanguisado.obert.ui.ObertTheme
import com.joanguisado.obert.web.TabManager
import java.io.File
import java.text.DateFormat
import java.util.Date

class ObertApp : Application() {
    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        bookmarks = BookmarkStore(this)
        history = HistoryStore(this)
        downloads = DownloadLog(this)
    }

    companion object {
        lateinit var settings: Settings
        lateinit var bookmarks: BookmarkStore
        lateinit var history: HistoryStore
        lateinit var downloads: DownloadLog
    }
}

class MainActivity : ComponentActivity() {
    lateinit var tabs: TabManager
        private set

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var permissionCallback: ((Boolean) -> Unit)? = null
    private var importCallback: ((String) -> Unit)? = null

    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCallback = null
    }
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        permissionCallback?.invoke(res.values.any { it })
        permissionCallback = null
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val result = runCatching {
            val html = contentResolver.openInputStream(uri)!!.bufferedReader().readText()
            val folder = NetscapeBookmarks.parse(html, "Imported from Chrome (${DateFormat.getDateInstance().format(Date())})")
            val n = folder.allLinks.size
            if (n == 0) "No bookmarks found. Use the .html file from Chrome’s “Export bookmarks”."
            else { ObertApp.bookmarks.importFolder(folder); "Imported $n bookmarks" }
        }.getOrElse { "Couldn’t read that file" }
        importCallback?.invoke(result) ?: tabs.toast(result)
    }
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri == null) return@registerForActivityResult
        val ok = runCatching {
            contentResolver.openOutputStream(uri)!!.use { it.write(NetscapeBookmarks.export(ObertApp.bookmarks.root).toByteArray()) }
        }.isSuccess
        tabs.toast(if (ok) "Bookmarks exported" else "Export failed")
    }
    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        tabs = TabManager(this)
        tabs.restoreSession()
        tabs.handleIntent(intent)
        handleDebugExtras(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("askedNotif", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedNotif", true).apply()
            requestPermissions(listOf(android.Manifest.permission.POST_NOTIFICATIONS)) {}
        }
        setContent { ObertTheme { BrowserRoot(tabs) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tabs.handleIntent(intent)
        handleDebugExtras(intent)
    }

    /** Extras used by the automated screenshot run: openUrl, extraTabs, screen. */
    var debugScreen: String? = null
        private set

    private fun handleDebugExtras(intent: Intent?) {
        intent ?: return
        intent.getStringExtra("extraTabs")?.split(',')?.filter { it.isNotBlank() }?.forEach { tabs.openTab(it, select = false) }
        debugScreen = intent.getStringExtra("screen")
    }

    override fun onPause() {
        super.onPause()
        tabs.saveSession()
        android.webkit.CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) tabs.allTabs.forEach { it.destroy() }
    }

    fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        return runCatching { fileChooser.launch(params.createIntent()); true }.getOrElse {
            fileCallback = null; callback.onReceiveValue(null); false
        }
    }

    fun requestPermissions(perms: List<String>, onResult: (Boolean) -> Unit) {
        if (perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) { onResult(true); return }
        permissionCallback = onResult
        permissionLauncher.launch(perms.toTypedArray())
    }

    fun importBookmarks(onDone: (String) -> Unit) {
        importCallback = onDone
        importLauncher.launch(arrayOf("text/html", "text/plain", "application/octet-stream", "*/*"))
    }

    fun exportBookmarks() = exportLauncher.launch("bookmarks-obert.html")

    fun shareText(text: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    fun shareFile(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    val isDefaultBrowser: Boolean
        get() = if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_BROWSER) else false

    fun requestDefaultBrowser() {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) { roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER)); return }
        }
        startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    }

    fun openSystemSettings(action: String) {
        runCatching { startActivity(Intent(action)) }.onFailure { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
    }
}
