package com.polemarxos.scanleaf.ui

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Texts

@Composable
fun ToolsScreen(vm: AppVM) = Scaffold(topBar = { Bar(stringResource(R.string.tools), { vm.back() }) }) { pad ->
    Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ToolCard(Icons.AutoMirrored.Filled.MergeType, R.string.t_merge, R.string.t_merge_text) { vm.startTool(ToolKind.MERGE) }
        ToolCard(Icons.Default.ContentCut, R.string.t_split, R.string.t_split_text) { vm.startTool(ToolKind.SPLIT) }
        ToolCard(Icons.Default.Lock, R.string.t_password, R.string.t_password_text) { vm.startTool(ToolKind.PASSWORD) }
        ToolCard(Icons.Default.FileOpen, R.string.t_edit, R.string.t_edit_text) { vm.startTool(ToolKind.SPLIT, asDocument = true) }
    }
}

@Composable
private fun ToolCard(icon: ImageVector, title: Int, text: Int, onClick: () -> Unit) =
    Card(onClick, shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 16.dp)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

@Composable
fun ToolScreen(vm: AppVM, host: Host, kind: ToolKind) {
    val files = vm.toolFiles
    val doc = vm.toolAsDocument
    val title = if (doc) R.string.t_edit else when (kind) { ToolKind.MERGE -> R.string.t_merge; ToolKind.SPLIT -> R.string.t_split; ToolKind.PASSWORD -> R.string.t_password }
    var unlock by remember { mutableStateOf<ToolFile?>(null) }
    Scaffold(topBar = { Bar(stringResource(title), { vm.back() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            files.forEachIndexed { i, f -> androidx.compose.runtime.key(f.id) {
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Row(Modifier.fillMaxWidth().then(if (f.locked) Modifier.clickable { unlock = f } else Modifier).padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (f.locked) Icons.Default.Lock else Icons.Default.PictureAsPdf, null, tint = if (f.locked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(f.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (f.locked) stringResource(R.string.tap_password) else pluralStringResource(R.plurals.pages, f.pages, f.pages), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { files.remove(f); f.file.delete() }) { Icon(Icons.Default.Close, stringResource(R.string.remove)) }
                    }
                    if (kind == ToolKind.MERGE && files.size > 1) Row(Modifier.align(Alignment.End)) {
                        IconButton(onClick = { files.add(i - 1, files.removeAt(i)) }, enabled = i > 0) { Icon(Icons.Default.ArrowUpward, stringResource(R.string.up)) }
                        IconButton(onClick = { files.add(i + 1, files.removeAt(i)) }, enabled = i < files.lastIndex) { Icon(Icons.Default.ArrowDownward, stringResource(R.string.down)) }
                    }
                }
            } }
            val many = kind == ToolKind.MERGE
            if (many || files.isEmpty()) OutlinedButton(onClick = { host.pickPdf(many) }, Modifier.fillMaxWidth()) {
                Icon(if (many) Icons.Default.Add else Icons.Default.FileOpen, null, Modifier.size(20.dp)); Text(stringResource(if (many) R.string.add_pdf else R.string.pick_pdf), Modifier.padding(start = 8.dp))
            }
            val one = files.firstOrNull()?.takeIf { !it.locked }
            when {
                doc -> if (one != null) {
                    Note(R.string.t_edit_note)
                    Button(onClick = { vm.pdfToDocument(one) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.open_as_doc)) }
                }
                many -> if (files.size > 1) {
                    val start = stringResource(R.string.merged_name)
                    var name by rememberSaveable { mutableStateOf(start) }
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.file_name)) })
                    if (files.any { it.locked }) Note(R.string.unlock_first)
                    SaveShare(files.none { it.locked }, { vm.runMerge(name, false, host) }, { vm.runMerge(name, true, host) })
                } else if (files.size == 1) Note(R.string.add_second)
                kind == ToolKind.SPLIT -> if (one != null) SplitPart(vm, host, one)
                else -> if (one != null) {
                    var pw by remember(one.id) { mutableStateOf("") }
                    if (one.password.isNotEmpty()) Note(R.string.t_password_remove)
                    PasswordField(pw, { pw = it }, stringResource(R.string.password_new))
                    Note(R.string.password_warn)
                    SaveShare(pw.isNotEmpty() || one.password.isNotEmpty(), { vm.runPassword(one, pw, false, host) }, { vm.runPassword(one, pw, true, host) })
                }
            }
            Note(if (doc) null else R.string.save_where)
        }
    }
    unlock?.let { f -> AskText(f.name, "", stringResource(R.string.open), { unlock = null }, password = true) { vm.unlockTool(f, it) } }
}

@Composable
private fun SplitPart(vm: AppVM, host: Host, f: ToolFile) {
    var each by rememberSaveable(f.id) { mutableStateOf(false) }
    var text by rememberSaveable(f.id) { mutableStateOf(if (f.pages > 1) "1-${f.pages / 2}, ${f.pages / 2 + 1}-${f.pages}" else "1") }
    val groups = if (each) (1..f.pages).map { it..it } else Texts.ranges(text, f.pages)
    Chips(null, listOf(false, true), each, { stringResource(if (it) R.string.each_page else R.string.by_ranges) }) { each = it }
    if (!each) OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, isError = groups == null, label = { Text(stringResource(R.string.page_groups)) },
        supportingText = { Text(stringResource(if (groups == null) R.string.groups_bad else R.string.groups_help, f.pages)) })
    if (groups != null) Text(pluralStringResource(R.plurals.makes_files, groups.size, groups.size), style = MaterialTheme.typography.bodyMedium)
    SaveShare(groups != null, { vm.runSplit(f, groups!!, false, host) }, { vm.runSplit(f, groups!!, true, host) })
}

@Composable
private fun Note(id: Int?) { if (id != null) Text(stringResource(id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
