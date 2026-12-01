package com.joanguisado.obert.data

import java.util.UUID

data class Bookmark(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String? = null,
    val children: List<Bookmark>? = null,
    val added: Long = System.currentTimeMillis(),
    /** "toolbar" = Chrome's Bookmarks bar, "favorites" = our Favorites folder. */
    val role: String? = null,
) {
    val isFolder get() = children != null

    val allLinks: List<Bookmark>
        get() = children?.flatMap { it.allLinks } ?: if (url != null) listOf(this) else emptyList()

    fun allFolders(depth: Int = 0): List<Pair<Bookmark, Int>> =
        if (children == null) emptyList() else listOf(this to depth) + children.flatMap { it.allFolders(depth + 1) }

    fun find(id: String): Bookmark? {
        if (this.id == id) return this
        children?.forEach { c -> c.find(id)?.let { return it } }
        return null
    }

    /** Returns a copy of the tree with [f] applied to node [id]. */
    fun update(id: String, f: (Bookmark) -> Bookmark): Bookmark =
        if (this.id == id) f(this) else copy(children = children?.map { it.update(id, f) })

    fun remove(id: String): Bookmark =
        copy(children = children?.filter { it.id != id }?.map { it.remove(id) })

    companion object {
        fun folder(title: String, role: String? = null, children: List<Bookmark> = emptyList()) =
            Bookmark(title = title, children = children, role = role)
        fun link(title: String, url: String) = Bookmark(title = title, url = url)
    }
}

data class HistoryEntry(val url: String, val title: String, val time: Long)

/**
 * Reads and writes the "Netscape bookmark file" format used by Chrome's
 * Bookmark manager › Export bookmarks / Import bookmarks.
 */
object NetscapeBookmarks {
    private class Node(var title: String, val url: String?, folder: Boolean, val role: String? = null, val added: Long? = null) {
        val kids: MutableList<Node>? = if (folder) mutableListOf() else null
        fun toBookmark(): Bookmark = Bookmark(
            title = title, url = url, children = kids?.map { it.toBookmark() },
            added = added ?: System.currentTimeMillis(), role = role
        )
    }

    private val tagRe = Regex("""<(/?)(dl|h3|a)\b([^>]*)>""", RegexOption.IGNORE_CASE)

    fun parse(html: String, folderTitle: String = "Imported from Chrome"): Bookmark {
        val root = Node(folderTitle, null, true)
        val stack = ArrayDeque<Node>()
        var pending: Node? = null
        for (m in tagRe.findAll(html)) {
            val closing = m.groupValues[1].isNotEmpty()
            val tag = m.groupValues[2].lowercase()
            val attrs = m.groupValues[3]
            val after = m.range.last + 1
            when {
                tag == "dl" && !closing -> {
                    val p = pending
                    if (p != null) { stack.addLast(p); pending = null } else stack.addLast(stack.lastOrNull() ?: root)
                }
                tag == "dl" && closing -> stack.removeLastOrNull()
                tag == "h3" && !closing -> {
                    val name = textUntil(html, after, "</h3>")
                    val toolbar = attr("PERSONAL_TOOLBAR_FOLDER", attrs)?.lowercase() == "true"
                    val f = Node(name, null, true, if (toolbar) "toolbar" else null, date(attr("ADD_DATE", attrs)))
                    (stack.lastOrNull() ?: root).kids?.add(f)
                    pending = f
                }
                tag == "a" && !closing -> {
                    val href = attr("HREF", attrs)?.let(::decodeEntities) ?: continue
                    val title = textUntil(html, after, "</a>").ifEmpty { href }
                    (stack.lastOrNull() ?: root).kids?.add(Node(title, href, false, null, date(attr("ADD_DATE", attrs))))
                }
            }
        }
        return root.toBookmark()
    }

    private fun textUntil(html: String, from: Int, closing: String): String {
        val end = html.indexOf(closing, from, ignoreCase = true).let { if (it < 0) minOf(from + 500, html.length) else it }
        return decodeEntities(html.substring(from, end).replace(Regex("<[^>]+>"), "")).trim()
    }

    private fun attr(name: String, attrs: String): String? =
        Regex("""$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.get(1)

    private fun date(s: String?): Long? = s?.toLongOrNull()?.times(1000)

    fun decodeEntities(s: String): String {
        if (!s.contains('&')) return s
        val numeric = Regex("&#(x?)([0-9a-fA-F]+);").replace(s) { m ->
            val v = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isNotEmpty()) 16 else 10)
            if (v != null) String(Character.toChars(v)) else m.value
        }
        return numeric.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
    }

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun export(root: Bookmark): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        sb.append("<!-- This is an automatically generated file.\n     It will be read and overwritten.\n     DO NOT EDIT! -->\n")
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        fun write(b: Bookmark, indent: Int) {
            val pad = "    ".repeat(indent)
            val date = b.added / 1000
            if (b.children != null) {
                val tb = if (b.role == "toolbar") " PERSONAL_TOOLBAR_FOLDER=\"true\"" else ""
                sb.append("$pad<DT><H3 ADD_DATE=\"$date\"$tb>${escape(b.title)}</H3>\n$pad<DL><p>\n")
                b.children.forEach { write(it, indent + 1) }
                sb.append("$pad</DL><p>\n")
            } else if (b.url != null) {
                sb.append("$pad<DT><A HREF=\"${escape(b.url)}\" ADD_DATE=\"$date\">${escape(b.title)}</A>\n")
            }
        }
        root.children?.forEach { write(it, 1) }
        sb.append("</DL><p>\n")
        return sb.toString()
    }
}
