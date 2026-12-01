package com.joanguisado.obert.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joanguisado.obert.data.UrlInput
import com.joanguisado.obert.web.BrowserTab
import com.joanguisado.obert.web.TabManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabSwitcher(m: TabManager, onClose: () -> Unit) {
    var showPrivate by remember { mutableStateOf(m.isPrivateMode) }
    var menu by remember { mutableStateOf(false) }
    val list = if (showPrivate) m.privateTabs else m.tabs

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 360.dp)) {
                        SegmentedButton(selected = !showPrivate, onClick = { showPrivate = false },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("${m.tabs.size} tabs") }
                        SegmentedButton(selected = showPrivate, onClick = { showPrivate = true },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Private (${m.privateTabs.size})") }
                    }
                },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, "Back") } },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(if (showPrivate) "Close all private tabs" else "Close all tabs") },
                                leadingIcon = { Icon(Icons.Filled.Close, null) },
                                onClick = { menu = false; m.closeAll(showPrivate); if (showPrivate) onClose() })
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { m.openTab(isPrivate = showPrivate); onClose() },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(if (showPrivate) "New private tab" else "New tab") },
                containerColor = if (showPrivate) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primaryContainer,
                contentColor = if (showPrivate) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
    ) { pad ->
        if (list.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(pad).padding(40.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.VisibilityOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.height(12.dp))
                Text("No private tabs", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(6.dp))
                Text("Private tabs don’t save history, and their cookies are deleted when you close them all.",
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(170.dp),
                modifier = Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(list, key = { it.id }) { t ->
                    TabCard(t, t.id == m.selectedId, onSelect = { m.select(t); onClose() }, onClose = { m.close(t) })
                }
            }
        }
    }
}

@Composable
private fun TabCard(t: BrowserTab, selected: Boolean, onSelect: () -> Unit, onClose: () -> Unit) {
    val accent = privateTint(t.isPrivate)
    Card(
        onClick = onSelect,
        shape = RoundedCornerShape(16.dp),
        border = if (selected) BorderStroke(3.dp, accent) else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().height(230.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SiteIcon(t.url, 16.dp, t.favicon)
            Spacer(Modifier.width(8.dp))
            Text(t.displayTitle, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = onClose, Modifier.size(36.dp)) { Icon(Icons.Filled.Close, "Close tab", Modifier.size(16.dp)) }
        }
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
            .background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
            val thumb = t.thumbnail
            when {
                thumb != null && !t.showsStartPage ->
                    Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                !t.showsStartPage && t.url != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SiteIcon(t.url, 48.dp, t.favicon)
                    Spacer(Modifier.height(8.dp))
                    Text(UrlInput.display(t.url), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                else -> Icon(if (t.isPrivate) Icons.Filled.VisibilityOff else Icons.Filled.LockOpen, null,
                    Modifier.size(34.dp), tint = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
