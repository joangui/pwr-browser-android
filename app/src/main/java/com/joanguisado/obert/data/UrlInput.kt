package com.joanguisado.obert.data

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

enum class SearchEngine(val label: String, private val base: String, private val suggest: String) {
    GOOGLE("Google", "https://www.google.com/search?q=", "https://suggestqueries.google.com/complete/search?client=firefox&q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=", "https://duckduckgo.com/ac/?type=list&q="),
    BING("Bing", "https://www.bing.com/search?q=", "https://api.bing.com/osjson.aspx?query="),
    ECOSIA("Ecosia", "https://www.ecosia.org/search?q=", "https://duckduckgo.com/ac/?type=list&q="),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?q=", "https://duckduckgo.com/ac/?type=list&q=");

    fun searchUrl(query: String) = base + encode(query)
    fun suggestionsUrl(query: String) = suggest + encode(query)

    companion object {
        fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }
}

/** Turns whatever was typed in the address bar into a URL (website or search). */
object UrlInput {
    private val schemeRe = Regex("^(https?://|about:|data:|file://)", RegexOption.IGNORE_CASE)
    private val ipRe = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    fun resolve(text: String, engine: SearchEngine): String {
        val t = text.trim()
        if (schemeRe.containsMatchIn(t) && !t.contains(' ')) return t
        if (!t.contains(' ') && looksLikeHost(t)) return (if (isLocal(t)) "http://" else "https://") + t
        return engine.searchUrl(t)
    }

    fun looksLikeHost(t: String): Boolean {
        val hostPort = t.substringBefore('/')
        val host = hostPort.substringBefore(':').lowercase()
        if (host == "localhost") return true
        if (ipRe.matches(host)) return true
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() }) return false
        val tld = labels.last()
        if (tld.length < 2 || !tld.all { it.isLetter() }) return false
        return host.all { it.isLetterOrDigit() || it == '-' || it == '.' }
    }

    private fun isLocal(t: String) =
        t.startsWith("localhost") || t.startsWith("127.") || t.startsWith("192.168.") || t.startsWith("10.")

    fun bareHost(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val h = try { URI(url).host } catch (_: Exception) { null } ?: return null
        return h.lowercase().removePrefix("www.")
    }

    fun display(url: String?): String = bareHost(url) ?: (url ?: "")

    fun isWeb(url: String?) = url != null && (url.startsWith("http://") || url.startsWith("https://"))

    /** If the URL is a search on a known engine, return the query (shown while editing). */
    fun searchQuery(url: String?): String? {
        val u = try { URI(url ?: return null) } catch (_: Exception) { return null }
        val host = u.host ?: return null
        if (listOf("google.", "duckduckgo.com", "bing.com", "ecosia.org", "startpage.com").none { host.contains(it) }) return null
        val q = u.rawQuery ?: return null
        return q.split('&').firstNotNullOfOrNull { p ->
            val (k, v) = p.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            if (k == "q" || k == "query") URLDecoder.decode(v, "UTF-8") else null
        }
    }
}
