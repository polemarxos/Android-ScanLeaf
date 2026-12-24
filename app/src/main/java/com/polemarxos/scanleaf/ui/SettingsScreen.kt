package com.polemarxos.scanleaf.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polemarxos.scanleaf.BuildConfig
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.Paper
import com.polemarxos.scanleaf.data.PdfSize
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.ThemeMode
import com.polemarxos.scanleaf.scan.Langs

@Composable
fun SettingsScreen(vm: AppVM, host: Host) {
    val c = LocalContext.current
    val s by Prefs.flow.collectAsState()
    val langs by Langs.installed.collectAsState()
    var choice by remember { mutableStateOf<Choice?>(null) }
    fun <T> pick(title: Int, all: List<T>, now: T, name: (T) -> Int, set: (T) -> Unit) { choice = Choice(c.getString(title), all.map { c.getString(name(it)) }, all.indexOf(now)) { set(all[it]) } }

    Scaffold(topBar = { Bar(stringResource(R.string.settings), { vm.back() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Group(R.string.g_scan, Icons.Default.DocumentScanner) {
                Toggle(R.string.s_auto, R.string.s_auto_text, s.autoShoot) { v -> Prefs.update { it.copy(autoShoot = v) } }
                Toggle(R.string.s_sheets, R.string.s_sheets_text, s.sheets) { v -> Prefs.update { it.copy(sheets = v) } }
                Toggle(R.string.s_flat, R.string.s_flat_text, s.flat) { v -> Prefs.update { it.copy(flat = v) } }
                Item(R.string.s_filter, stringResource(filterName(s.filter))) { pick(R.string.s_filter, Filter.entries, s.filter, ::filterName) { v -> Prefs.update { it.copy(filter = v) } } }
            }
            Group(R.string.g_text, Icons.Default.TextFields) {
                val l = loc()
                Item(R.string.languages, if (langs.isEmpty()) stringResource(R.string.lang_none) else Langs.all.filter { it.code in langs }.joinToString(", ") { it.name(l) }) { vm.open(Screen.Languages) }
                Toggle(R.string.s_autotext, R.string.s_autotext_text, s.autoText) { v -> Prefs.update { it.copy(autoText = v) } }
            }
            Group(R.string.g_pdf, Icons.Default.PictureAsPdf) {
                Item(R.string.paper, stringResource(paperName(s.paper))) { pick(R.string.paper, Paper.entries, s.paper, ::paperName) { v -> Prefs.update { it.copy(paper = v) } } }
                Item(R.string.quality, stringResource(sizeName(s.size))) { pick(R.string.quality, PdfSize.entries, s.size, ::sizeName) { v -> Prefs.update { it.copy(size = v) } } }
            }
            Group(R.string.g_lock, Icons.Default.Lock) { Toggle(R.string.s_lock, R.string.s_lock_text, s.lock) { host.setLock(it) } }
            Group(R.string.g_backup, Icons.Default.Backup) {
                Item(R.string.b_save, stringResource(R.string.b_save_text)) { host.saveBackup() }
                Item(R.string.b_open, stringResource(R.string.b_open_text)) { host.openBackup() }
            }
            Group(R.string.g_look, Icons.Default.Palette) {
                val all = listOf("" to R.string.by_phone, "en" to R.string.lang_en, "el" to R.string.lang_el)
                val now = all.firstOrNull { it.first == host.language() } ?: all[0]
                Item(R.string.s_language, stringResource(now.second)) { pick(R.string.s_language, all, now, { it.second }) { host.setLanguage(it.first) } }
                fun name(t: ThemeMode) = when (t) { ThemeMode.SYSTEM -> R.string.by_phone; ThemeMode.LIGHT -> R.string.theme_light; ThemeMode.DARK -> R.string.theme_dark }
                Item(R.string.s_theme, stringResource(name(s.theme))) { pick(R.string.s_theme, ThemeMode.entries, s.theme, ::name) { v -> Prefs.update { it.copy(theme = v) } } }
                if (Build.VERSION.SDK_INT >= 31) Toggle(R.string.s_dynamic, R.string.s_dynamic_text, s.dynamicColor) { v -> Prefs.update { it.copy(dynamicColor = v) } }
            }
            Group(R.string.g_update, Icons.Default.SystemUpdate) {
                Toggle(R.string.s_auto_update, null, s.autoUpdate) { v -> Prefs.update { it.copy(autoUpdate = v) } }
                Item(R.string.check_updates, stringResource(R.string.version_x, BuildConfig.VERSION_NAME)) { host.checkUpdates() }
            }
            Text(stringResource(R.string.about), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    choice?.let { ch -> ChoiceDialog(ch) { choice = null } }
}

@Composable
private fun Group(title: Int, icon: ImageVector, content: @Composable () -> Unit) =
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(title), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }

@Composable
private fun Item(title: Int, subtitle: String, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
    Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Toggle(title: Int, subtitle: Int?, value: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(stringResource(subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(value, onChange, Modifier.padding(start = 12.dp))
    }
