package com.joanguisado.obert.ui

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.joanguisado.obert.ObertApp
import com.joanguisado.obert.data.Bookmark
import com.joanguisado.obert.data.DownloadRecord
import com.joanguisado.obert.data.HistoryEntry
import com.joanguisado.obert.data.UrlInput
import com.joanguisado.obert.web.TabManager
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(m: TabManager, initial: Screen, onClose: () -> Unit, onOpen: (String, Boolean) -> Unit) {
    val sections = listOf(Screen.BOOKMARKS to "Bookmarks", Screen.HISTORY to "History", Screen.DOWNLOADS to "Downloads")
    var current by remember { mutableStateOf(initial) }
    val folderStack = remember { mutableStateListOf<String>() }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        val folder = folderStack.lastOrNull()?.let { ObertApp.bookmarks.root.find(it) }
                        Text(if (current == Screen.BOOKMARKS && folder != null) folder.title else sections.first { it.first == current }.second)
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (current == Screen.BOOKMARKS && folderStack.isNotEmpty()) folderStack.removeAt(folderStack.lastIndex) else onClose()
                        }) { Icon(Icons.Filled.ArrowBack, "Back") }
                    },
                )
                PrimaryTabRow(selectedTabIndex = sections.indexOfFirst { it.first == current }) {
                    sections.forEach { (s, label) ->
                        Tab(selected = current == s, onClick = { current = s }, text = { Text(label) })
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (current) {
                Screen.BOOKMARKS -> BookmarksList(folderStack.lastOrNull() ?: ObertApp.bookmarks.root.id,
                    onFolder = { folderStack.add(it) }, onOpen = onOpen)
                Screen.HISTORY -> HistoryList(onOpen)
                else -> DownloadsList(m)
            }
        }
    }
}

// ------------------------------------------------------------------ bookmarks
@Composable
private fun BookmarksList(folderId: String, onFolder: (String) -> Unit, onOpen: (String, Boolean) -> Unit) {
    val store = ObertApp.bookmarks
    val folder = store.root.find(folderId) ?: store.root
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    var newFolder by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        val kids = folder.children ?: emptyList()
        if (kids.isEmpty()) {
            EmptyState(Icons.Filled.Bookmarks, "No bookmarks here", "Star pages from the menu, or import your Chrome bookmarks in Settings.")
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
            items(kids, key = { it.id }) { b ->
                var menu by remember { mutableStateOf(false) }
                ListItem(
                    headlineContent = { Text(b.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = if (b.isFolder) { { Text("${b.allLinks.size} bookmarks") } } else { { Text(UrlInput.display(b.url), maxLines = 1) } },
                    leadingContent = {
                        if (b.isFolder) Icon(if (b.role == "favorites") Icons.Filled.Star else Icons.Filled.Folder, null,
                            tint = MaterialTheme.colorScheme.primary)
                        else SiteIcon(b.url, 30.dp)
                    },
                    trailingContent = {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(menu, { menu = false }) {
                                if (b.isFolder) {
                                    DropdownMenuItem(text = { Text("Open all in new tabs") }, onClick = {
                                        menu = false; b.allLinks.take(20).forEach { l -> l.url?.let { onOpen(it, true) } }
                                    })
                                } else {
                                    DropdownMenuItem(text = { Text("Open in new tab") }, onClick = { menu = false; b.url?.let { onOpen(it, true) } })
                                }
                                DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; editing = b })
                                val idx = kids.indexOf(b)
                                if (idx > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; store.move(folder.id, idx, idx - 1) })
                                if (idx < kids.lastIndex) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; store.move(folder.id, idx, idx + 1) })
                                if (b.role != "favorites") DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; store.remove(b.id) })
                            }
                        }
                    },
                    modifier = Modifier.clickable { if (b.isFolder) onFolder(b.id) else b.url?.let { onOpen(it, false) } },
                )
            }
        }
        ExtendedFloatingActionButton(
            onClick = { newFolder = true },
            icon = { Icon(Icons.Filled.CreateNewFolder, null) }, text = { Text("New folder") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    editing?.let { b ->
        var title by remember(b.id) { mutableStateOf(b.title) }
        var url by remember(b.id) { mutableStateOf(b.url ?: "") }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (b.isFolder) "Edit folder" else "Edit bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Name") }, singleLine = true)
                    if (!b.isFolder) OutlinedTextField(url, { url = it }, label = { Text("URL") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { store.update(b.id, title, url.ifBlank { null }); editing = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
    if (newFolder) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFolder = false },
            title = { Text("New folder") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { if (name.isNotBlank()) store.add(Bookmark.folder(name.trim()), folder.id); newFolder = false }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { newFolder = false }) { Text("Cancel") } },
        )
    }
}

// ------------------------------------------------------------------ history
@Composable
private fun HistoryList(onOpen: (String, Boolean) -> Unit) {
    val store = ObertApp.history
    var q by remember { mutableStateOf("") }
    var clearDialog by remember { mutableStateOf(false) }
    val items = remember(q, store.entries) { if (q.isBlank()) store.entries.take(1000) else store.search(q, 300) }
    val groups = remember(items) { items.groupBy { dayLabel(it.time) } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, Modifier.weight(1f), placeholder = { Text("Search history") },
                leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true, shape = MaterialTheme.shapes.extraLarge)
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { clearDialog = true }, enabled = store.entries.isNotEmpty()) { Text("Clear…") }
        }
        if (store.entries.isEmpty()) EmptyState(Icons.Filled.History, "No history yet", "Pages you visit appear here. Private tabs are never saved.")
        LazyColumn(Modifier.fillMaxSize()) {
            groups.forEach { (label, list) ->
                item(key = "h-$label") {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp))
                }
                items(list, key = { "${it.url}-${it.time}" }) { e -> HistoryRow(e, onOpen) }
            }
        }
    }
    if (clearDialog) {
        val now = System.currentTimeMillis()
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("Clear history") },
            text = {
                Column {
                    listOf("Last hour" to now - 3_600_000L, "Last 24 hours" to now - 86_400_000L, "All time" to 0L).forEach { (label, since) ->
                        TextButton(onClick = { store.clear(since); clearDialog = false }) { Text(label) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { clearDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun HistoryRow(e: HistoryEntry, onOpen: (String, Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(e.title.ifBlank { UrlInput.display(e.url) }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(UrlInput.display(e.url) + " · " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(e.time)), maxLines = 1) },
        leadingContent = { SiteIcon(e.url, 30.dp) },
        trailingContent = { IconButton(onClick = { ObertApp.history.remove(e) }) { Icon(Icons.Filled.Close, "Remove") } },
        modifier = Modifier.clickable { onOpen(e.url, false) },
    )
}

private fun dayLabel(t: Long): String = when {
    DateUtils.isToday(t) -> "Today"
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateFormat.getDateInstance(DateFormat.FULL).format(Date(t))
}

// ------------------------------------------------------------------ downloads
@Composable
private fun DownloadsList(m: TabManager) {
    val ctx = LocalContext.current
    val log = ObertApp.downloads
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Icon(Icons.Filled.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Open Downloads") }
            TextButton(onClick = { log.clear() }, enabled = log.items.isNotEmpty()) { Text("Clear list") }
        }
        if (log.items.isEmpty()) EmptyState(Icons.Filled.Download, "No downloads", "Files you download are saved in your phone’s Downloads folder.")
        LazyColumn(Modifier.fillMaxSize()) {
            items(log.items, key = { "${it.id}-${it.time}" }) { r ->
                ListItem(
                    headlineContent = { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(r.time))) },
                    leadingContent = { Icon(iconFor(r.name), null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { IconButton(onClick = { log.remove(r) }) { Icon(Icons.Filled.Close, "Remove from list") } },
                    modifier = Modifier.clickable { openDownload(ctx, r, m) },
                )
            }
        }
    }
}

private fun openDownload(ctx: Context, r: DownloadRecord, m: TabManager) {
    val uri: Uri? = r.uri?.let(Uri::parse) ?: runCatching {
        (ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).getUriForDownloadedFile(r.id)
    }.getOrNull()
    if (uri == null) { m.toast("The file isn’t available (still downloading or deleted)"); return }
    val mime = r.mime ?: ctx.contentResolver.getType(uri) ?: "*/*"
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { m.toast("No app can open this file") }
}

private fun iconFor(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
    "pdf" -> Icons.Filled.PictureAsPdf
    "jpg", "jpeg", "png", "gif", "webp", "heic" -> Icons.Filled.Image
    "mp4", "mkv", "webm", "mov" -> Icons.Filled.Movie
    "mp3", "m4a", "ogg", "wav" -> Icons.Filled.AudioFile
    "zip", "rar", "7z", "gz" -> Icons.Filled.FolderZip
    "apk" -> Icons.Filled.Android
    "html", "htm" -> Icons.Filled.Article
    else -> Icons.Filled.InsertDriveFile
}

@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 80.dp, start = 40.dp, end = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

