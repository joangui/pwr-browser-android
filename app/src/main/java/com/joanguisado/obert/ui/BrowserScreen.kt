package com.joanguisado.obert.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.joanguisado.obert.MainActivity
import com.joanguisado.obert.ObertApp
import com.joanguisado.obert.data.UrlInput
import com.joanguisado.obert.web.BrowserTab
import com.joanguisado.obert.web.PaywallStatus
import com.joanguisado.obert.web.SiteAsk
import com.joanguisado.obert.web.TabManager
import kotlinx.coroutines.delay

enum class Screen { BROWSER, TABS, BOOKMARKS, HISTORY, DOWNLOADS, SETTINGS }

@Composable
fun BrowserRoot(m: TabManager) {
    val activity = LocalContext.current as MainActivity
    var screen by remember { mutableStateOf(Screen.BROWSER) }
    var editing by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    val tab = m.selected

    LaunchedEffect(Unit) {
        when (activity.debugScreen) {
            "tabs" -> { delay(9000); m.selected?.captureThumbnail(); screen = Screen.TABS }
            "settings" -> screen = Screen.SETTINGS
            "bookmarks" -> screen = Screen.BOOKMARKS
            "edit" -> { delay(1500); editing = true }
        }
    }

    BackHandler(enabled = true) {
        when {
            m.fullscreen != null -> m.exitFullscreen()
            screen != Screen.BROWSER -> screen = Screen.BROWSER
            editing -> editing = false
            finding -> { finding = false; tab?.clearFind() }
            tab != null && tab.webView.canGoBack() -> tab.goBack()
            tab != null && tab.openerId != null -> m.close(tab)
            else -> activity.moveTaskToBack(true)
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (tab != null) {
            BrowserScreen(m, tab, editing, { editing = it }, finding, { finding = it; if (!it) tab.clearFind() }) { screen = it }
        }
        when (screen) {
            Screen.TABS -> TabSwitcher(m, onClose = { screen = Screen.BROWSER })
            Screen.BOOKMARKS, Screen.HISTORY, Screen.DOWNLOADS -> LibraryScreen(
                m, initial = screen, onClose = { screen = Screen.BROWSER },
                onOpen = { url, newTab ->
                    screen = Screen.BROWSER
                    if (newTab) m.openTab(url, isPrivate = m.isPrivateMode) else m.selected?.load(url)
                })
            Screen.SETTINGS -> SettingsScreen(m, onClose = { screen = Screen.BROWSER })
            Screen.BROWSER -> {}
        }
        m.fullscreen?.let { fs -> FullscreenVideo(fs.view) }
        m.linkMenu?.let { menu -> LinkMenuSheet(m, menu) { m.linkMenu = null } }
        m.siteAsk?.let { ask -> SiteAskDialog(ask) { allow -> m.answerSiteAsk(allow) } }
    }
}

@Composable
private fun BrowserScreen(
    m: TabManager, tab: BrowserTab,
    editing: Boolean, setEditing: (Boolean) -> Unit,
    finding: Boolean, setFinding: (Boolean) -> Unit,
    navigate: (Screen) -> Unit,
) {
    val wide = isWide()
    val barColor = if (tab.isPrivate) Color(0xFF2B2235) else MaterialTheme.colorScheme.surfaceContainer
    val onBar = if (tab.isPrivate) Color.White else MaterialTheme.colorScheme.onSurface

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.background(barColor).statusBarsPadding()) {
            if (wide) TabStrip(m)
            CompositionLocalProvider(LocalContentColor provides onBar) {
                Toolbar(m, tab, wide, editing, setEditing, { setFinding(true) }, navigate)
            }
            ProgressLine(tab)
        }
        AnimatedVisibility(finding) { FindBar(tab) { setFinding(false) } }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(tab.id) { WebContent(m, tab) }
            if (tab.showsStartPage) StartPage(m, tab)
            if (editing) Suggestions(m, tab) { setEditing(false) }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun WebContent(m: TabManager, tab: BrowserTab) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                val srl = m.refreshers.getOrPut(tab.id) {
                    SwipeRefreshLayout(ctx).apply {
                        (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
                        addView(tab.webView, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        setOnRefreshListener { tab.reload() }
                        setOnChildScrollUpCallback { _, _ -> tab.webView.scrollY > 0 }
                        setColorSchemeColors(android.graphics.Color.rgb(0xC2, 0x41, 0x0C))
                    }
                }
                (srl.parent as? ViewGroup)?.removeView(srl)
                addView(srl, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        },
    )
}

@Composable
private fun ProgressLine(tab: BrowserTab) {
    Box(Modifier.fillMaxWidth().height(2.dp)) {
        if (tab.isLoading && tab.progress < 100) {
            LinearProgressIndicator(
                progress = { tab.progress / 100f },
                modifier = Modifier.fillMaxSize(),
                color = privateTint(tab.isPrivate),
                trackColor = Color.Transparent,
                drawStopIndicator = {},
            )
        }
    }
}

// ------------------------------------------------------------------ toolbar
@Composable
private fun Toolbar(
    m: TabManager, tab: BrowserTab, wide: Boolean,
    editing: Boolean, setEditing: (Boolean) -> Unit, onFind: () -> Unit, navigate: (Screen) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (wide && !editing) {
            IconButton(onClick = { tab.goBack() }, enabled = tab.canGoBack) { Icon(Icons.Filled.ArrowBack, "Back") }
            IconButton(onClick = { tab.goForward() }, enabled = tab.canGoForward) { Icon(Icons.Filled.ArrowForward, "Forward") }
            IconButton(onClick = { if (tab.isLoading) tab.stop() else tab.reload() }) {
                Icon(if (tab.isLoading) Icons.Filled.Close else Icons.Filled.Refresh, "Reload")
            }
            IconButton(onClick = { tab.showsStartPage = true }) { Icon(Icons.Filled.Home, "Home") }
        }
        AddressField(m, tab, editing, setEditing, Modifier.weight(1f))
        if (!editing) {
            if (wide) {
                val starred = ObertApp.bookmarks.isBookmarked(tab.url)
                IconButton(onClick = {
                    val u = tab.url ?: return@IconButton
                    if (starred) ObertApp.bookmarks.removeLinks(u) else ObertApp.bookmarks.addLink(tab.title, u)
                }, enabled = tab.url != null && !tab.showsStartPage) {
                    Icon(if (starred) Icons.Filled.Star else Icons.Filled.StarBorder, "Bookmark",
                        tint = if (starred) privateTint(tab.isPrivate) else LocalContentColor.current)
                }
            }
            TabsCountButton(m, tab) { tab.captureThumbnail(); navigate(Screen.TABS) }
            OverflowMenu(m, tab, wide, onFind, navigate)
        }
    }
}

@Composable
private fun AddressField(m: TabManager, tab: BrowserTab, editing: Boolean, setEditing: (Boolean) -> Unit, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var value by remember(tab.id) { mutableStateOf(TextFieldValue("")) }
    val pillColor = if (tab.isPrivate) Color(0xFF3B3046) else MaterialTheme.colorScheme.surfaceContainerHighest

    LaunchedEffect(editing) {
        if (editing) {
            val start = UrlInput.searchQuery(tab.url) ?: if (tab.showsStartPage) "" else (tab.url ?: "")
            value = TextFieldValue(start, TextRange(0, start.length))
            ObertSuggestState.query = start
            delay(50)
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }

    LaunchedEffect(ObertSuggestState.query) {
        val q = ObertSuggestState.query
        if (editing && q != value.text) value = TextFieldValue(q, TextRange(q.length))
    }

    Row(
        modifier.height(46.dp).padding(horizontal = 4.dp).clip(RoundedCornerShape(23.dp)).background(pillColor)
            .clickable(enabled = !editing) { setEditing(true) }
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (editing) {
            Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = LocalContentColor.current.copy(alpha = 0.7f))
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = value,
                onValueChange = { value = it; ObertSuggestState.query = it.text },
                singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, color = LocalContentColor.current),
                cursorBrush = SolidColor(privateTint(tab.isPrivate)),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onGo = { tab.submit(value.text); setEditing(false); keyboard?.hide() }),
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.text.isEmpty()) Text("Search or type web address", color = LocalContentColor.current.copy(alpha = 0.55f), fontSize = 16.sp)
                        inner()
                    }
                },
            )
            if (value.text.isNotEmpty()) {
                IconButton(onClick = { value = TextFieldValue(""); ObertSuggestState.query = "" }) { Icon(Icons.Filled.Close, "Clear") }
            }
            TextButton(onClick = { setEditing(false); keyboard?.hide() }) { Text("Cancel", color = privateTint(tab.isPrivate)) }
        } else {
            val secure = tab.url?.startsWith("https://") == true
            when {
                tab.showsStartPage || tab.url == null ->
                    Icon(Icons.Filled.Search, null, Modifier.size(19.dp), tint = LocalContentColor.current.copy(alpha = 0.7f))
                secure -> Icon(Icons.Filled.Lock, "Secure", Modifier.size(16.dp), tint = LocalContentColor.current.copy(alpha = 0.7f))
                else -> Icon(Icons.Filled.Warning, "Not secure", Modifier.size(17.dp), tint = Color(0xFFE8590C))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (tab.showsStartPage || tab.url == null) "Search or type web address" else UrlInput.display(tab.url),
                fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (tab.showsStartPage) LocalContentColor.current.copy(alpha = 0.6f) else LocalContentColor.current,
                modifier = Modifier.weight(1f),
            )
            PaywallIndicator(tab)
            if (tab.blockedCount > 0 && !tab.showsStartPage) {
                Box(Modifier.padding(horizontal = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, "Blocked ${tab.blockedCount} trackers", Modifier.size(16.dp),
                            tint = LocalContentColor.current.copy(alpha = 0.6f))
                        Text("${tab.blockedCount}", fontSize = 11.sp, color = LocalContentColor.current.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PaywallIndicator(tab: BrowserTab) {
    when (tab.paywall) {
        PaywallStatus.NONE -> {}
        PaywallStatus.DETECTED -> IconButton(onClick = { tab.unlockPaywall() }, Modifier.size(38.dp)) {
            Icon(Icons.Filled.LockOpen, "Unlock paywall", tint = Color(0xFFE8590C))
        }
        PaywallStatus.WORKING -> Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        }
        PaywallStatus.UNLOCKED -> IconButton(onClick = { tab.readerView() }, Modifier.size(38.dp)) {
            Icon(Icons.Filled.VerifiedUser, "Unlocked – open reader view", tint = Color(0xFF2F9E44))
        }
        PaywallStatus.FAILED -> IconButton(onClick = { tab.readerView() }, Modifier.size(38.dp)) {
            Icon(Icons.Filled.Lock, "Could not unlock", tint = LocalContentColor.current.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun TabsCountButton(m: TabManager, tab: BrowserTab, onClick: () -> Unit) {
    val n = if (tab.isPrivate) m.privateTabs.size else m.tabs.size
    IconButton(onClick = onClick) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(5.dp))
                .background(Color.Transparent)
                .padding(0.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = RoundedCornerShape(5.dp), color = Color.Transparent,
                border = androidx.compose.foundation.BorderStroke(1.8.dp, LocalContentColor.current),
                modifier = Modifier.fillMaxSize()) {}
            Text(if (n > 99) "99+" else "$n", fontSize = 12.sp, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun OverflowMenu(m: TabManager, tab: BrowserTab, wide: Boolean, onFind: () -> Unit, navigate: (Screen) -> Unit) {
    val activity = LocalContext.current as MainActivity
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.width(260.dp)) {
            val page = !tab.showsStartPage && tab.url != null
            if (!wide) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    IconButton(onClick = { open = false; tab.goBack() }, enabled = tab.canGoBack) { Icon(Icons.Filled.ArrowBack, "Back") }
                    IconButton(onClick = { open = false; tab.goForward() }, enabled = tab.canGoForward) { Icon(Icons.Filled.ArrowForward, "Forward") }
                    val starred = ObertApp.bookmarks.isBookmarked(tab.url)
                    IconButton(onClick = {
                        open = false
                        val u = tab.url ?: return@IconButton
                        if (starred) ObertApp.bookmarks.removeLinks(u) else { ObertApp.bookmarks.addLink(tab.title, u); m.toast("Bookmarked") }
                    }, enabled = page) { Icon(if (starred) Icons.Filled.Star else Icons.Filled.StarBorder, "Bookmark") }
                    IconButton(onClick = { open = false; if (tab.isLoading) tab.stop() else tab.reload() }, enabled = page) {
                        Icon(if (tab.isLoading) Icons.Filled.Close else Icons.Filled.Refresh, "Reload")
                    }
                }
                HorizontalDivider()
            }
            MenuItem("New tab", Icons.Filled.Add) { open = false; m.openTab() }
            MenuItem("New private tab", Icons.Filled.VisibilityOff) { open = false; m.openTab(isPrivate = true) }
            HorizontalDivider()
            MenuItem("Bookmarks", Icons.Filled.Bookmarks) { open = false; navigate(Screen.BOOKMARKS) }
            MenuItem("History", Icons.Filled.History) { open = false; navigate(Screen.HISTORY) }
            MenuItem("Downloads", Icons.Filled.Download) { open = false; navigate(Screen.DOWNLOADS) }
            HorizontalDivider()
            MenuItem("Reader view", Icons.Filled.Article, enabled = page) { open = false; tab.readerView() }
            MenuItem("Unlock paywall", Icons.Filled.LockOpen, enabled = page) { open = false; tab.unlockPaywall() }
            MenuItem("Share…", Icons.Filled.Share, enabled = page) { open = false; tab.url?.let(activity::shareText) }
            MenuItem("Find in page", Icons.Filled.FindInPage, enabled = page) { open = false; onFind() }
            MenuItem("Translate", Icons.Filled.Translate, enabled = page) { open = false; tab.translate() }
            DropdownMenuItem(
                text = { Text("Desktop site") },
                leadingIcon = { Icon(Icons.Filled.DesktopWindows, null) },
                trailingIcon = { Checkbox(checked = tab.desktopMode, onCheckedChange = null) },
                onClick = { open = false; tab.toggleDesktop() },
                enabled = page,
            )
            MenuItem("Add to Home screen", Icons.Filled.AddToHomeScreen, enabled = page) { open = false; addShortcut(activity, tab) }
            MenuItem(if (ObertApp.settings.isExcluded(tab.url)) "Allow paywall unlock here" else "Never unlock on this site",
                Icons.Filled.Block, enabled = page) { open = false; ObertApp.settings.toggleExcluded(tab.url) }
            HorizontalDivider()
            MenuItem("Settings", Icons.Filled.Settings) { open = false; navigate(Screen.SETTINGS) }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick, enabled = enabled)
}

private fun addShortcut(activity: MainActivity, tab: BrowserTab) {
    val url = tab.url ?: return
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url), activity, MainActivity::class.java)
    val icon = tab.favicon?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) }
        ?: androidx.core.graphics.drawable.IconCompat.createWithResource(activity, com.joanguisado.obert.R.mipmap.ic_launcher)
    val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(activity, "site-" + url.hashCode())
        .setShortLabel(tab.title.ifBlank { UrlInput.display(url) }.take(24))
        .setIcon(icon).setIntent(intent).build()
    if (!androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(activity, info, null)) {
        activity.tabs.toast("Your launcher doesn’t support shortcuts")
    }
}

// ------------------------------------------------------------------ tablet tab strip
@Composable
private fun TabStrip(m: TabManager) {
    val list = m.tabs + m.privateTabs
    val state = rememberLazyListState()
    LaunchedEffect(m.selectedId) {
        val i = list.indexOfFirst { it.id == m.selectedId }
        if (i >= 0) state.animateScrollToItem(i)
    }
    Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 8.dp, top = 6.dp), verticalAlignment = Alignment.Bottom) {
        LazyRow(state = state, modifier = Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(list, key = { it.id }) { t -> TabChip(m, t, t.id == m.selectedId) }
        }
        IconButton(onClick = { m.openTab(isPrivate = m.isPrivateMode) }, Modifier.size(38.dp)) { Icon(Icons.Filled.Add, "New tab") }
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
private fun TabChip(m: TabManager, t: BrowserTab, selected: Boolean) {
    val bg = when {
        selected && t.isPrivate -> Color(0xFF3B3046)
        selected -> MaterialTheme.colorScheme.surface
        else -> Color.Transparent
    }
    Row(
        Modifier.width(210.dp).fillMaxHeight().clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).background(bg)
            .clickable { m.select(t) }.padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (t.isPrivate) Icon(Icons.Filled.VisibilityOff, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
        else if (t.isLoading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        else SiteIcon(t.url, 16.dp, t.favicon)
        Spacer(Modifier.width(8.dp))
        Text(t.displayTitle, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
            color = if (t.isPrivate && selected) Color.White else MaterialTheme.colorScheme.onSurface)
        IconButton(onClick = { m.close(t) }, Modifier.size(30.dp)) {
            Icon(Icons.Filled.Close, "Close tab", Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------ find in page
@Composable
private fun FindBar(tab: BrowserTab, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q, onValueChange = { q = it; tab.find(it) }, singleLine = true,
                placeholder = { Text("Find in page") },
                modifier = Modifier.weight(1f).focusRequester(focus),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { tab.findNext(true) }),
            )
            val (cur, total) = tab.findResult
            Text(if (q.isEmpty()) "" else "$cur/$total", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = { tab.findNext(false) }) { Icon(Icons.Filled.KeyboardArrowUp, "Previous") }
            IconButton(onClick = { tab.findNext(true) }) { Icon(Icons.Filled.KeyboardArrowDown, "Next") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
        }
    }
}

// ------------------------------------------------------------------ fullscreen video
@Composable
private fun FullscreenVideo(view: android.view.View) {
    val activity = LocalContext.current as MainActivity
    DisposableEffect(view) {
        val ctl = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { ctl.show(WindowInsetsCompat.Type.systemBars()) }
    }
    AndroidView(
        factory = { ctx -> FrameLayout(ctx).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            (view.parent as? ViewGroup)?.removeView(view)
            addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } },
        modifier = Modifier.fillMaxSize().background(Color.Black),
    )
}

// ------------------------------------------------------------------ dialogs / sheets
@Composable
private fun SiteAskDialog(ask: SiteAsk, answer: (Boolean) -> Unit) {
    val what = when (ask) {
        is SiteAsk.Media -> ask.label
        is SiteAsk.Location -> "know your location"
    }
    AlertDialog(
        onDismissRequest = { answer(false) },
        icon = { Icon(if (ask is SiteAsk.Location) Icons.Filled.LocationOn else Icons.Filled.Videocam, null) },
        title = { Text(ask.origin) },
        text = { Text("This site wants to $what.") },
        confirmButton = { TextButton(onClick = { answer(true) }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { answer(false) }) { Text("Block") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkMenuSheet(m: TabManager, menu: com.joanguisado.obert.web.LinkMenu, onDismiss: () -> Unit) {
    val activity = LocalContext.current as MainActivity
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(menu.link ?: menu.image ?: "", Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            menu.link?.let { link ->
                SheetItem("Open in new tab", Icons.Filled.Add) { onDismiss(); m.openTab(link, isPrivate = menu.tab.isPrivate, select = false); m.toast("Opened in background") }
                SheetItem("Open in private tab", Icons.Filled.VisibilityOff) { onDismiss(); m.openTab(link, isPrivate = true) }
                SheetItem("Copy link address", Icons.Filled.ContentCopy) { onDismiss(); clipboard.setText(androidx.compose.ui.text.AnnotatedString(link)) }
                SheetItem("Share link", Icons.Filled.Share) { onDismiss(); activity.shareText(link) }
                SheetItem("Add to bookmarks", Icons.Filled.StarBorder) { onDismiss(); ObertApp.bookmarks.addLink(UrlInput.display(link), link); m.toast("Bookmarked") }
                SheetItem("Download link", Icons.Filled.Download) { onDismiss(); m.download(menu.tab, link, null, null, null) }
            }
            menu.image?.let { img ->
                if (menu.link != null) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                SheetItem("Open image in new tab", Icons.Filled.Image) { onDismiss(); m.openTab(img, isPrivate = menu.tab.isPrivate) }
                SheetItem("Download image", Icons.Filled.Download) { onDismiss(); m.download(menu.tab, img, null, null, null) }
            }
        }
    }
}

@Composable
private fun SheetItem(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(text) },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
