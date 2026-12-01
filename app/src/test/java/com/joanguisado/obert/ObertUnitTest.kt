package com.joanguisado.obert

import com.joanguisado.obert.data.Bookmark
import com.joanguisado.obert.data.NetscapeBookmarks
import com.joanguisado.obert.data.SearchEngine
import com.joanguisado.obert.data.UrlInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlInputTest {
    @Test fun domainsBecomeHttps() {
        assertEquals("https://example.com", UrlInput.resolve("example.com", SearchEngine.GOOGLE))
        assertEquals("https://uoc.edu/estudis", UrlInput.resolve(" uoc.edu/estudis ", SearchEngine.GOOGLE))
    }
    @Test fun fullUrlsKept() = assertEquals("http://a.b/c?d=1", UrlInput.resolve("http://a.b/c?d=1", SearchEngine.GOOGLE))
    @Test fun localAddresses() {
        assertEquals("http://localhost:8080", UrlInput.resolve("localhost:8080", SearchEngine.GOOGLE))
        assertEquals("http://192.168.1.1", UrlInput.resolve("192.168.1.1", SearchEngine.GOOGLE))
    }
    @Test fun searches() {
        assertEquals("https://www.google.com/search?q=hello%20world", UrlInput.resolve("hello world", SearchEngine.GOOGLE))
        assertEquals("https://duckduckgo.com/?q=a%26b%3Dc", UrlInput.resolve("a&b=c", SearchEngine.DUCKDUCKGO))
        assertEquals("cafè", UrlInput.searchQuery("https://www.google.com/search?q=caf%C3%A8"))
        assertNull(UrlInput.searchQuery("https://example.com/?q=x"))
    }
    @Test fun bareHost() = assertEquals("lavanguardia.com", UrlInput.bareHost("https://www.lavanguardia.com/x"))
}

class NetscapeTest {
    private val export = """
        <!DOCTYPE NETSCAPE-Bookmark-file-1>
        <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
        <TITLE>Bookmarks</TITLE>
        <H1>Bookmarks</H1>
        <DL><p>
            <DT><H3 ADD_DATE="1700000000" PERSONAL_TOOLBAR_FOLDER="true">Bookmarks bar</H3>
            <DL><p>
                <DT><A HREF="https://www.uoc.edu/" ADD_DATE="1700000002" ICON="data:image/png;base64,AAA">UOC</A>
                <DT><H3 ADD_DATE="1700000003">News &amp; Press</H3>
                <DL><p>
                    <DT><A HREF="https://www.ara.cat/?a=1&amp;b=2" ADD_DATE="1700000004">Ara &#8211; Diari</A>
                </DL><p>
            </DL><p>
            <DT><H3 ADD_DATE="1700000005">Other bookmarks</H3>
            <DL><p>
                <DT><A HREF="https://github.com/">GitHub</A>
            </DL><p>
        </DL><p>
    """.trimIndent()

    @Test fun parsesChromeExport() {
        val root = NetscapeBookmarks.parse(export)
        assertEquals(2, root.children!!.size)
        val bar = root.children!![0]
        assertEquals("Bookmarks bar", bar.title)
        assertEquals("toolbar", bar.role)
        assertEquals("https://www.uoc.edu/", bar.children!![0].url)
        val news = bar.children!![1]
        assertEquals("News & Press", news.title)
        assertEquals("Ara – Diari", news.children!![0].title)
        assertEquals("https://www.ara.cat/?a=1&b=2", news.children!![0].url)
        assertEquals(3, root.allLinks.size)
    }

    @Test fun exportRoundTrip() {
        val root = NetscapeBookmarks.parse(export)
        val html = NetscapeBookmarks.export(Bookmark.folder("Bookmarks", children = listOf(root)))
        assertTrue(html.startsWith("<!DOCTYPE NETSCAPE-Bookmark-file-1>"))
        val again = NetscapeBookmarks.parse(html)
        assertEquals(root.allLinks.map { it.url }, again.allLinks.map { it.url })
        assertEquals(root.allLinks.map { it.title }, again.allLinks.map { it.title })
    }

    @Test fun treeEdits() {
        var root = Bookmark.folder("Bookmarks", children = listOf(Bookmark.folder("A")))
        val a = root.children!![0]
        root = root.update(a.id) { it.copy(children = it.children!! + Bookmark.link("x", "https://x.org")) }
        assertEquals(1, root.allLinks.size)
        root = root.remove(root.allLinks[0].id)
        assertEquals(0, root.allLinks.size)
    }
}
