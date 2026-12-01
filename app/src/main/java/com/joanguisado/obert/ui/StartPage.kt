package com.joanguisado.obert.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joanguisado.obert.ObertApp
import com.joanguisado.obert.data.Net2
import com.joanguisado.obert.data.UrlInput
import com.joanguisado.obert.web.BrowserTab
import com.joanguisado.obert.web.TabManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Text currently typed in the address bar (shared between the field and the suggestion list). */
object ObertSuggestState {
    var query by mutableStateOf("")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StartPage(m: TabManager, tab: BrowserTab) {
    val favs = ObertApp.bookmarks.favorites.take(12)
    val top = if (tab.isPrivate) emptyList() else ObertApp.history.topSites(8)
    val wide = isWide()
    val cols = if (wide) 6 else 4

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (wide) 64.dp else 40.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (tab.isPrivate) Icons.Filled.VisibilityOff else Icons.Filled.LockOpen, null,
                    Modifier.size(34.dp), tint = privateTint(tab.isPrivate))
                Spacer(Modifier.width(10.dp))
                Text(if (tab.isPrivate) "Private tab" else "Obert", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            }
            if (tab.isPrivate) {
                Spacer(Modifier.height(14.dp))
                Text(
                    if (m.privateProfileSupported)
                        "Pages you view in private tabs won’t stay in history, and cookies and site data are deleted when you close all private tabs."
                    else
                        "Pages you view in private tabs won’t stay in history. Update Android System WebView to also keep cookies separate.",
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 520.dp),
                )
            }
            Spacer(Modifier.height(32.dp))
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                if (favs.isNotEmpty()) {
                    SectionTitle("Favorites")
                    TileGrid(favs.map { Triple(it.title, it.url ?: "", it.id) }, cols, tab, m)
                    Spacer(Modifier.height(24.dp))
                }
                if (top.isNotEmpty()) {
                    SectionTitle("Frequently visited")
                    TileGrid(top.map { Triple(UrlInput.display(it.url), it.url, it.url) }, cols, tab, m)
                }
                if (favs.isEmpty() && top.isEmpty() && !tab.isPrivate) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Feature(Icons.Filled.LockOpen, "Paywalls are unlocked automatically")
                            Feature(Icons.Filled.Shield, "Ads and trackers are blocked")
                            Feature(Icons.Filled.Bookmarks, "Import your Chrome bookmarks in Settings")
                            Feature(Icons.Filled.Key, "Google Password Manager fills in passwords")
                        }
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SectionTitle(s: String) {
    Text(s, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 14.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TileGrid(items: List<Triple<String, String, String>>, cols: Int, tab: BrowserTab, m: TabManager) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items.chunked(cols).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (title, url, _) ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .combinedClickable(onClick = { tab.load(url) }, onLongClick = { m.openTab(url, select = false); m.toast("Opened in new tab") })
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(56.dp)) {
                            Box(contentAlignment = Alignment.Center) { SiteIcon(url, 30.dp) }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(title, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ------------------------------------------------------------------ address-bar suggestions
@Composable
fun Suggestions(m: TabManager, tab: BrowserTab, onDone: () -> Unit) {
    val q = ObertSuggestState.query
    var remote by remember { mutableStateOf<List<String>>(emptyList()) }
    val settings = ObertApp.settings

    LaunchedEffect(q) {
        remote = emptyList()
        if (q.isBlank() || !settings.suggestions || tab.isPrivate) return@LaunchedEffect
        delay(150)
        remote = withContext(Dispatchers.IO) { Net2.suggestions(settings.searchEngine.suggestionsUrl(q)) }
    }

    val local = remember(q) {
        if (q.isBlank()) emptyList() else {
            val lq = q.lowercase()
            val seen = HashSet<String>()
            val b = ObertApp.bookmarks.allLinks.filter { (it.title.lowercase().contains(lq) || (it.url ?: "").lowercase().contains(lq)) && seen.add(it.url ?: "") }
                .take(3).map { Triple(it.title, it.url ?: "", true) }
            val h = ObertApp.history.search(q, 10).filter { seen.add(it.url) }.take(6 - b.size)
                .map { Triple(it.title.ifBlank { UrlInput.display(it.url) }, it.url, false) }
            b + h
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn(Modifier.fillMaxSize()) {
            if (q.isBlank() && tab.url != null && !tab.showsStartPage) {
                item {
                    ListItem(
                        headlineContent = { Text(tab.title.ifBlank { UrlInput.display(tab.url) }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(tab.url ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { SiteIcon(tab.url, 28.dp, tab.favicon) },
                    )
                    HorizontalDivider()
                }
            }
            items(local) { (title, url, isBookmark) ->
                ListItem(
                    headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(UrlInput.display(url), maxLines = 1) },
                    leadingContent = { Icon(if (isBookmark) Icons.Filled.Star else Icons.Filled.History, null) },
                    modifier = Modifier.clickable { tab.load(url); onDone() },
                )
            }
            items(remote) { s ->
                ListItem(
                    headlineContent = { Text(s) },
                    leadingContent = { Icon(Icons.Filled.Search, null) },
                    trailingContent = {
                        IconButton(onClick = { ObertSuggestState.query = s }) { Icon(Icons.Filled.NorthWest, "Use this text") }
                    },
                    modifier = Modifier.clickable { tab.submit(s); onDone() },
                )
            }
        }
    }
}
