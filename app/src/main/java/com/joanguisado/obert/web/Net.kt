package com.joanguisado.obert.web

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.charset.Charset
import java.util.Locale

/** Cookie-less HTTP used by the paywall engine (a "fresh session", like archive.is gets). */
object Net {
    class Result(val status: Int, val contentType: String?, val finalUrl: String, val body: ByteArray) {
        val mime: String get() = contentType?.substringBefore(';')?.trim()?.lowercase() ?: ""
        val charset: Charset
            get() = contentType?.let { Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
                ?.let { runCatching { Charset.forName(it) }.getOrNull() }
                ?: sniffCharset(body) ?: Charsets.UTF_8
        fun text(): String = String(body, charset)
    }

    private fun sniffCharset(b: ByteArray): Charset? {
        val head = String(b, 0, minOf(b.size, 2048), Charsets.ISO_8859_1)
        return Regex("<meta[^>]+charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
    }

    /** Blocking GET without cookies. Call from a background thread. */
    fun get(url: String, userAgent: String, accept: String, maxBytes: Int = 8_000_000): Result? = runCatching {
        var u = URL(url)
        repeat(6) {
            val c = (u.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 20_000
                useCaches = false
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", accept)
                setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag() + ",en;q=0.8")
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc == null) return@runCatching null
                u = URL(u, loc)
                return@repeat
            }
            val stream: InputStream? = if (code >= 400) c.errorStream else c.inputStream
            val bytes = stream?.use { readLimited(it, maxBytes) } ?: ByteArray(0)
            val ct = c.contentType
            c.disconnect()
            return@runCatching Result(code, ct, u.toString(), bytes)
        }
        null
    }.getOrNull()

    private fun readLimited(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun dataUrl(r: Result): String = "data:${r.mime};base64," + Base64.encodeToString(r.body, Base64.NO_WRAP)

    /** Refuses local / private-network hosts so web pages can't use the bridge to probe your network. */
    fun isPublicHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val h = host.lowercase()
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".internal")) return false
        return runCatching {
            InetAddress.getAllByName(h).none { it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress }
        }.getOrDefault(false)
    }

    fun userAgents(context: Context): Pair<String, String> {
        val def = runCatching { android.webkit.WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
        // Remove the WebView markers so sites (and Google sign-in) treat Obert like Chrome.
        val mobile = def.replace("; wv)", ")").replace(Regex("Version/\\d+\\.\\d+ "), "")
        val chrome = Regex("Chrome/([\\d.]+)").find(def)?.groupValues?.get(1) ?: "131.0.0.0"
        val desktop = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
        return mobile to desktop
    }
}

/** Third-party ad / tracker blocking by domain, plus a cosmetic stylesheet. */
class AdBlocker(context: Context) {
    private val domains: Set<String> = runCatching {
        context.assets.open("adblock.txt").bufferedReader().readLines().map { it.trim() }.filter { it.isNotEmpty() }.toHashSet()
    }.getOrDefault(emptySet())

    fun isBlocked(host: String?, pageHost: String?): Boolean {
        if (host == null) return false
        val h = host.lowercase()
        if (pageHost != null && sameSite(h, pageHost)) return false
        var d = h
        while (true) {
            if (d in domains) return true
            val i = d.indexOf('.')
            if (i < 0) return false
            d = d.substring(i + 1)
        }
    }

    private fun sameSite(a: String, b: String): Boolean {
        fun base(h: String) = h.split('.').takeLast(2).joinToString(".")
        return base(a) == base(b.lowercase())
    }

    val cosmeticScript = """
        (function(){ if (document.getElementById('obert-cosmetic')) return;
          var s = document.createElement('style'); s.id = 'obert-cosmetic';
          s.textContent = "ins.adsbygoogle,.adsbygoogle,[id^='div-gpt-ad'],[id^='google_ads_iframe'],[id^='taboola-'],.OUTBRAIN,.trc_related_container,[data-google-query-id],.ad-slot,.advertisement{display:none!important}";
          (document.head||document.documentElement).appendChild(s); })();
    """.trimIndent()

    companion object {
        val paywallVendors = listOf(
            "tinypass.com", "piano.io", "npttech.com", "cxense.com", "poool.fr", "poool.tech", "zephr.com",
            "laterpay.net", "evolok.net", "pelcro.com", "qiota.com", "wallkit.net", "fewcents.co", "paywall.cc"
        )
        fun isPaywallVendor(host: String?): Boolean {
            val h = host?.lowercase() ?: return false
            return paywallVendors.any { h == it || h.endsWith(".$it") }
        }
    }
}
