package com.joanguisado.obert.ui

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.joanguisado.obert.BuildConfig
import com.joanguisado.obert.MainActivity
import com.joanguisado.obert.ObertApp
import com.joanguisado.obert.data.PaywallMode
import com.joanguisado.obert.data.SearchEngine
import com.joanguisado.obert.web.TabManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(m: TabManager, onClose: () -> Unit) {
    val s = ObertApp.settings
    val activity = LocalContext.current as MainActivity
    var dialog by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Header("General") }
            item {
                SettingRow(Icons.Filled.Search, "Search engine", s.searchEngine.label) { dialog = "engine" }
                SwitchRow(Icons.Filled.TipsAndUpdates, "Search suggestions", null, s.suggestions) { s.updateSuggestions(it) }
                SwitchRow(Icons.Filled.Tab, "Reopen tabs at launch", null, s.restoreTabs) { s.updateRestoreTabs(it) }
                SettingRow(Icons.Filled.OpenInBrowser, "Default browser",
                    if (activity.isDefaultBrowser) "Obert opens your links" else "Make Obert open links from other apps") { activity.requestDefaultBrowser() }
            }

            item { Header("Paywall reader") }
            item {
                SettingRow(Icons.Filled.LockOpen, "When a paywall is found", s.paywallMode.label) { dialog = "paywall" }
                if (s.paywallMode == PaywallMode.AUTO) {
                    ListItem(
                        headlineContent = { Text("Countdown before unlocking: ${s.countdown} s") },
                        supportingContent = {
                            Slider(value = s.countdown.toFloat(), onValueChange = { s.updateCountdown(it.toInt()) }, valueRange = 0f..10f, steps = 9)
                        },
                        leadingContent = { Icon(Icons.Filled.Timer, null) },
                    )
                }
                SwitchRow(Icons.Filled.CloudDownload, "Fresh copy without cookies", "Re-fetches the page like a first-time visitor", s.cleanFetch) { s.updateCleanFetch(it) }
                SwitchRow(Icons.Filled.Block, "Reload with paywall scripts blocked", "Last resort for script-based paywalls", s.cleanReload) { s.updateCleanReload(it) }
                SettingRow(Icons.Filled.DoNotDisturbOn, "Never unlock on", if (s.excluded.isEmpty()) "No sites" else s.excluded.joinToString(", ")) { dialog = "excluded" }
                Text(
                    "Everything runs on your phone, with no outside service. Hard paywalls that never send the article to the browser can’t be unlocked.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
            }

            item { Header("Privacy & content") }
            item {
                SwitchRow(Icons.Filled.Shield, "Block ads and trackers", null, s.blockAds) { s.updateBlockAds(it) }
                SwitchRow(Icons.Filled.DarkMode, "Dark mode for websites", "When the phone uses a dark theme", s.webDarkMode) {
                    s.updateWebDarkMode(it); m.applySettingsToAll()
                }
                ListItem(
                    headlineContent = { Text("Text size: ${s.textZoom}%") },
                    supportingContent = {
                        Slider(value = s.textZoom.toFloat(), onValueChange = { s.updateTextZoom((it / 10).toInt() * 10); m.applySettingsToAll() },
                            valueRange = 50f..200f)
                    },
                    leadingContent = { Icon(Icons.Filled.FormatSize, null) },
                )
                SettingRow(Icons.Filled.DeleteSweep, "Clear browsing data", "History, cookies, site data and cache") { dialog = "clear" }
            }

            item { Header("Chrome") }
            item {
                SettingRow(Icons.Filled.FileDownload, "Import bookmarks from Chrome",
                    "Chrome › Bookmark manager › ⋮ › Export bookmarks, then pick the .html file") {
                    activity.importBookmarks { info = it }
                }
                SettingRow(Icons.Filled.FileUpload, "Export bookmarks for Chrome", "Creates a file Chrome can import") { activity.exportBookmarks() }
                SettingRow(Icons.Filled.Key, "Use passwords from Google Password Manager", "Set Google as the Autofill service") { dialog = "passwords" }
            }

            item { Header("About") }
            item {
                SettingRow(Icons.Filled.Info, "Obert ${BuildConfig.VERSION_NAME}", "Android System WebView engine · Readability © Mozilla (Apache-2.0)") {}
            }
        }
    }

    when (dialog) {
        "engine" -> ChoiceDialog("Search engine", SearchEngine.entries.map { it.label }, s.searchEngine.ordinal,
            onPick = { s.updateSearchEngine(SearchEngine.entries[it]) }, onDismiss = { dialog = null })
        "paywall" -> ChoiceDialog("When a paywall is found", PaywallMode.entries.map { it.label }, s.paywallMode.ordinal,
            onPick = { s.updatePaywallMode(PaywallMode.entries[it]) }, onDismiss = { dialog = null })
        "excluded" -> {
            var text by remember { mutableStateOf(s.excluded.joinToString("\n")) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Never unlock on") },
                text = {
                    Column {
                        Text("One site per line, e.g. sites you subscribe to.", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(text, { text = it }, minLines = 4, placeholder = { Text("example.com") })
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        s.updateExcluded(text.split('\n', ',', ' ').map { it.removePrefix("https://").removePrefix("http://").substringBefore('/') })
                        dialog = null
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            )
        }
        "clear" -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Filled.DeleteSweep, null) },
            title = { Text("Clear browsing data?") },
            text = { Text("Deletes history, cookies, site data and cached files. You’ll be signed out of most sites.") },
            confirmButton = {
                TextButton(onClick = {
                    ObertApp.history.clear()
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                    m.allTabs.forEach { it.webView.clearCache(true); it.webView.clearHistory() }
                    dialog = null
                    m.toast("Browsing data cleared")
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
        )
        "passwords" -> AlertDialog(
            onDismissRequest = { dialog = null },
            icon = { Icon(Icons.Filled.Key, null) },
            title = { Text("Passwords from your Google account") },
            text = {
                Text("Obert uses Android Autofill, so the passwords you saved in Chrome (Google Password Manager) fill in here too.\n\n" +
                    "Open Settings › Passwords & accounts (or Google › Autofill) and make sure “Autofill service” is set to Google. " +
                    "Then tap a username or password field on any site.")
            },
            confirmButton = {
                TextButton(onClick = { dialog = null; activity.openSystemSettings(android.provider.Settings.ACTION_SETTINGS) }) {
                    Text("Open Settings")
                }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Close") } },
        )
    }
    info?.let { msg ->
        AlertDialog(onDismissRequest = { info = null }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { info = null }) { Text("OK") } })
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, top = 24.dp, bottom = 4.dp))
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, label ->
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().selectable(selected = i == selected, onClick = { onPick(i); onDismiss() }).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = i == selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
