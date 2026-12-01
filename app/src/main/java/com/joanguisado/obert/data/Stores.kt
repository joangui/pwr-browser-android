package com.joanguisado.obert.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

enum class PaywallMode(val label: String) { AUTO("Unlock automatically"), ASK("Ask me first"), OFF("Off") }

class Settings(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var searchEngine by mutableStateOf(runCatching { SearchEngine.valueOf(p.getString("engine", "GOOGLE")!!) }.getOrDefault(SearchEngine.GOOGLE))
        private set
    var suggestions by mutableStateOf(p.getBoolean("suggestions", true))
        private set
    var blockAds by mutableStateOf(p.getBoolean("blockAds", true))
        private set
    var restoreTabs by mutableStateOf(p.getBoolean("restoreTabs", true))
        private set
    var paywallMode by mutableStateOf(runCatching { PaywallMode.valueOf(p.getString("paywallMode", "AUTO")!!) }.getOrDefault(PaywallMode.AUTO))
        private set
    var countdown by mutableStateOf(p.getInt("countdown", 2))
        private set
    var cleanFetch by mutableStateOf(p.getBoolean("cleanFetch", true))
        private set
    var cleanReload by mutableStateOf(p.getBoolean("cleanReload", true))
        private set
    var excluded by mutableStateOf(p.getStringSet("excluded", emptySet())!!.toList().sorted())
        private set
    var webDarkMode by mutableStateOf(p.getBoolean("webDarkMode", true))
        private set
    var textZoom by mutableStateOf(p.getInt("textZoom", 100))
        private set

    fun updateSearchEngine(v: SearchEngine) { searchEngine = v; p.edit().putString("engine", v.name).apply() }
    fun updateSuggestions(v: Boolean) { suggestions = v; p.edit().putBoolean("suggestions", v).apply() }
    fun updateBlockAds(v: Boolean) { blockAds = v; p.edit().putBoolean("blockAds", v).apply() }
    fun updateRestoreTabs(v: Boolean) { restoreTabs = v; p.edit().putBoolean("restoreTabs", v).apply() }
    fun updatePaywallMode(v: PaywallMode) { paywallMode = v; p.edit().putString("paywallMode", v.name).apply() }
    fun updateCountdown(v: Int) { countdown = v.coerceIn(0, 10); p.edit().putInt("countdown", countdown).apply() }
    fun updateCleanFetch(v: Boolean) { cleanFetch = v; p.edit().putBoolean("cleanFetch", v).apply() }
    fun updateCleanReload(v: Boolean) { cleanReload = v; p.edit().putBoolean("cleanReload", v).apply() }
    fun updateWebDarkMode(v: Boolean) { webDarkMode = v; p.edit().putBoolean("webDarkMode", v).apply() }
    fun updateTextZoom(v: Int) { textZoom = v.coerceIn(50, 250); p.edit().putInt("textZoom", textZoom).apply() }
    fun updateExcluded(list: List<String>) {
        excluded = list.map { it.trim().lowercase().removePrefix("www.") }.filter { it.isNotEmpty() }.distinct().sorted()
        p.edit().putStringSet("excluded", excluded.toSet()).apply()
    }

    fun isExcluded(url: String?): Boolean {
        val h = UrlInput.bareHost(url) ?: return false
        return excluded.any { h == it || h.endsWith(".$it") }
    }
    fun toggleExcluded(url: String?) {
        val h = UrlInput.bareHost(url) ?: return
        updateExcluded(if (h in excluded) excluded - h else excluded + h)
    }

    var sessionUrls: List<String>
        get() = p.getString("session", null)?.let { s -> JSONArray(s).let { a -> List(a.length()) { a.getString(it) } } } ?: emptyList()
        set(v) { p.edit().putString("session", JSONArray(v).toString()).apply() }
    var sessionIndex: Int
        get() = p.getInt("sessionIndex", 0)
        set(v) { p.edit().putInt("sessionIndex", v).apply() }
}

class BookmarkStore(context: Context) {
    private val file = File(context.filesDir, "bookmarks.json")
    var root by mutableStateOf(load() ?: Bookmark.folder("Bookmarks", children = listOf(
        Bookmark.folder("Favorites", role = "favorites"),
        Bookmark.folder("Mobile bookmarks")
    )))
        private set

    val mobileFolderId: String get() = root.children?.firstOrNull { it.title == "Mobile bookmarks" }?.id ?: root.id
    val allLinks: List<Bookmark> get() = root.allLinks

    /** Favorites folder, then links from imported Chrome "Bookmarks bar" folders. */
    val favorites: List<Bookmark>
        get() {
            val out = mutableListOf<Bookmark>()
            root.children?.firstOrNull { it.role == "favorites" }?.children?.filter { !it.isFolder }?.let(out::addAll)
            fun walk(b: Bookmark) {
                if (b.role == "toolbar") b.children?.filter { !it.isFolder }?.let(out::addAll)
                b.children?.forEach(::walk)
            }
            walk(root)
            return out
        }

    fun isBookmarked(url: String?) = url != null && allLinks.any { it.url == url }

    fun add(item: Bookmark, folderId: String? = null) {
        val target = folderId ?: mobileFolderId
        set(root.update(target) { it.copy(children = (it.children ?: emptyList()) + item) })
    }
    fun addLink(title: String, url: String, folderId: String? = null) =
        add(Bookmark.link(title.ifBlank { UrlInput.display(url) }, url), folderId)
    fun update(id: String, title: String, url: String?) =
        set(root.update(id) { if (it.isFolder) it.copy(title = title) else it.copy(title = title, url = url ?: it.url) })
    fun remove(id: String) = set(root.remove(id))
    fun removeLinks(url: String) { var r = root; allLinks.filter { it.url == url }.forEach { r = r.remove(it.id) }; set(r) }
    fun move(folderId: String, from: Int, to: Int) = set(root.update(folderId) { f ->
        val kids = f.children?.toMutableList() ?: return@update f
        if (from !in kids.indices) return@update f
        val item = kids.removeAt(from)
        kids.add(to.coerceIn(0, kids.size), item)
        f.copy(children = kids)
    })
    fun importFolder(folder: Bookmark) = set(root.copy(children = (root.children ?: emptyList()) + folder))

    private fun set(r: Bookmark) {
        root = r
        val json = toJson(r).toString()
        ioScope.launch { file.writeText(json) }
    }

    private fun load(): Bookmark? = runCatching { fromJson(JSONObject(file.readText())) }.getOrNull()

    private fun toJson(b: Bookmark): JSONObject = JSONObject().apply {
        put("id", b.id); put("title", b.title); put("added", b.added)
        b.url?.let { put("url", it) }
        b.role?.let { put("role", it) }
        b.children?.let { kids -> put("children", JSONArray().apply { kids.forEach { put(toJson(it)) } }) }
    }

    private fun fromJson(o: JSONObject): Bookmark = Bookmark(
        id = o.getString("id"), title = o.optString("title"),
        url = if (o.has("url")) o.getString("url") else null,
        children = o.optJSONArray("children")?.let { a -> List(a.length()) { fromJson(a.getJSONObject(it)) } },
        added = o.optLong("added", System.currentTimeMillis()),
        role = if (o.has("role")) o.getString("role") else null,
    )
}

class HistoryStore(context: Context) {
    private val file = File(context.filesDir, "history.json")
    var entries by mutableStateOf(load())
        private set
    private var saveJob: Job? = null

    fun record(url: String, title: String) {
        if (!UrlInput.isWeb(url)) return
        val first = entries.firstOrNull()
        entries = if (first != null && first.url == url && System.currentTimeMillis() - first.time < 60_000) {
            listOf(first.copy(title = title.ifBlank { first.title })) + entries.drop(1)
        } else {
            (listOf(HistoryEntry(url, title, System.currentTimeMillis())) + entries).take(5000)
        }
        save()
    }

    fun updateTitle(url: String, title: String) {
        if (title.isBlank()) return
        val i = entries.indexOfFirst { it.url == url }
        if (i in 0..4) { entries = entries.toMutableList().also { it[i] = it[i].copy(title = title) }; save() }
    }

    fun remove(e: HistoryEntry) { entries = entries - e; save() }
    fun clear(since: Long = 0L) { entries = entries.filter { it.time < since }; save() }

    fun search(q: String, limit: Int = 50): List<HistoryEntry> {
        val lq = q.lowercase()
        val seen = HashSet<String>()
        return entries.asSequence()
            .filter { (lq.isEmpty() || it.title.lowercase().contains(lq) || it.url.lowercase().contains(lq)) && seen.add(it.url) }
            .take(limit).toList()
    }

    fun topSites(limit: Int = 8): List<HistoryEntry> =
        entries.take(2000).groupBy { UrlInput.bareHost(it.url) }.filterKeys { it != null }
            .entries.sortedByDescending { it.value.size }.take(limit)
            .map { (host, list) -> list.first().copy(url = "https://${java.net.URI(list.first().url).host}/", title = host ?: "") }

    private fun save() {
        saveJob?.cancel()
        val snapshot = entries
        saveJob = ioScope.launch {
            delay(1500)
            val a = JSONArray()
            snapshot.forEach { a.put(JSONObject().put("u", it.url).put("t", it.title).put("d", it.time)) }
            file.writeText(a.toString())
        }
    }

    private fun load(): List<HistoryEntry> = runCatching {
        val a = JSONArray(file.readText())
        List(a.length()) { a.getJSONObject(it).let { o -> HistoryEntry(o.getString("u"), o.optString("t"), o.getLong("d")) } }
    }.getOrDefault(emptyList())
}

data class DownloadRecord(val id: Long, val name: String, val mime: String?, val time: Long, val uri: String? = null)

class DownloadLog(context: Context) {
    private val p = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    var items by mutableStateOf(load())
        private set

    fun add(r: DownloadRecord) { items = (listOf(r) + items).take(200); save() }
    fun remove(r: DownloadRecord) { items = items - r; save() }
    fun clear() { items = emptyList(); save() }

    private fun save() {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("n", it.name).put("m", it.mime ?: "").put("t", it.time).put("u", it.uri ?: "")) }
        p.edit().putString("items", a.toString()).apply()
    }
    private fun load(): List<DownloadRecord> = runCatching {
        val a = JSONArray(p.getString("items", "[]"))
        List(a.length()) { a.getJSONObject(it).let { o ->
            DownloadRecord(o.getLong("id"), o.getString("n"), o.optString("m").ifEmpty { null }, o.getLong("t"), o.optString("u").ifEmpty { null })
        } }
    }.getOrDefault(emptyList())
}
