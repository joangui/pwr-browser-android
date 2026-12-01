package com.joanguisado.obert.data

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** Search suggestions in the OpenSearch format: ["query", ["s1", "s2", …]]. */
object Net2 {
    fun suggestions(url: String): List<String> = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000; readTimeout = 4000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Obert")
        }
        val text = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        c.disconnect()
        val arr = JSONArray(text).getJSONArray(1)
        List(minOf(arr.length(), 6)) { arr.getString(it) }
    }.getOrDefault(emptyList())
}
