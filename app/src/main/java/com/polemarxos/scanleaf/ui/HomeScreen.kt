package com.polemarxos.scanleaf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Texts
import com.polemarxos.scanleaf.data.Doc

@Composable
fun HomeScreen(vm: AppVM, host: Host, startSelection: Set<String> = emptySet(), startSearch: String = "") {
    val docs by vm.store.docs.collectAsState()
    val folders by vm.store.folders.collectAsState()
    var query by rememberSaveable { mutableStateOf(startSearch) }
    var chosen by remember { mutableStateOf(startSelection) }
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<String?>(null) }
    val folder = vm.currentFolder?.takeIf { it in folders }
    val shown = remember(docs, query, folder) {
        docs.filter { d -> d.pages.isNotEmpty() && (folder == null || d.folder == folder) && (query.isBlank() || Texts.matches(query, d.title, d.text)) }
    }
    BackHandler(chosen.isNotEmpty() || query.isNotEmpty() || folder != null) {
        if (chosen.isNotEmpty()) chosen = emptySet() else if (query.isNotEmpty()) query = "" else vm.currentFolder = null
    }

    Scaffold(
        topBar = {
            if (chosen.isEmpty()) Bar(stringResource(R.string.app_name), null) {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun item(id: Int, f: () -> Unit) = DropdownMenuItem({ Text(stringResource(id)) }, { menu = false; f() })
                    item(R.string.tools) { vm.open(Screen.Tools) }
                    if (folder != null) {
                        item(R.string.folder_rename) { ask = "rename" }
                        item(R.string.folder_delete) { ask = "deleteFolder" }
                    }
                    item(R.string.settings) { vm.open(Screen.Settings) }
                }
            } else Bar("${chosen.size}", { chosen = emptySet() }) {
                if (chosen.size > 1) IconButton(onClick = { ask = "merge" }) { Icon(Icons.AutoMirrored.Filled.MergeType, stringResource(R.string.merge)) }
                IconButton(onClick = { ask = "move" }) { Icon(Icons.Default.Folder, stringResource(R.string.move)) }
                IconButton(onClick = { vm.shareDocs(chosen, host); chosen = emptySet() }) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
                IconButton(onClick = { ask = "delete" }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
            }
        },
        floatingActionButton = {
            if (chosen.isEmpty()) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = { ask = "import" }, containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                    Icon(Icons.Default.AddPhotoAlternate, stringResource(R.string.import_file))
                }
                ExtendedFloatingActionButton(onClick = { vm.startCamera(null) }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Default.DocumentScanner, null) }, text = { Text(stringResource(R.string.scan)) })
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, shape = RoundedCornerShape(28.dp),
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, stringResource(R.string.clear)) } })
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                item { FilterChip(folder == null, { vm.currentFolder = null }, { Text(stringResource(R.string.all)) }) }
                items(folders) { f -> FilterChip(folder == f, { vm.currentFolder = if (folder == f) null else f }, { Text(f, maxLines = 1) }, leadingIcon = { Icon(Icons.Default.Folder, null, Modifier.size(18.dp)) }) }
                item { IconButton(onClick = { ask = "newFolder" }) { Icon(Icons.Default.CreateNewFolder, stringResource(R.string.folder_new)) } }
            }
            if (shown.isEmpty()) {
                if (query.isNotBlank()) EmptyState(Icons.Default.SearchOff, stringResource(R.string.nothing_found), stringResource(R.string.nothing_found_text))
                else if (folder != null) EmptyState(Icons.Default.Folder, stringResource(R.string.empty_folder), stringResource(R.string.empty_folder_text))
                else EmptyState(Icons.Default.DocumentScanner, stringResource(R.string.empty_title), stringResource(R.string.empty_text))
            } else LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 150.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.id }) { d ->
                    DocRow(vm, d, query, d.id in chosen,
                        onClick = { if (chosen.isEmpty()) vm.open(Screen.Document(d.id)) else chosen = if (d.id in chosen) chosen - d.id else chosen + d.id },
                        onLong = { chosen = chosen + d.id })
                }
            }
        }
    }

    val close = { ask = null }
    when (ask) {
        "newFolder" -> AskText(stringResource(R.string.folder_new), "", stringResource(R.string.ok), close) { vm.store.addFolder(it); vm.currentFolder = it }
        "rename" -> AskText(stringResource(R.string.folder_rename), folder.orEmpty(), stringResource(R.string.ok), close) { vm.store.renameFolder(folder!!, it); vm.currentFolder = it }
        "deleteFolder" -> Ask(stringResource(R.string.folder_delete_q, folder.orEmpty()), stringResource(R.string.folder_delete_text), stringResource(R.string.delete), close, true) { vm.store.deleteFolder(folder!!); vm.currentFolder = null }
        "delete" -> Ask(pluralStringResource(R.plurals.delete_docs, chosen.size, chosen.size), stringResource(R.string.no_undo), stringResource(R.string.delete), close, true) { vm.deleteDocs(chosen); chosen = emptySet() }
        "merge" -> Ask(pluralStringResource(R.plurals.merge_docs, chosen.size, chosen.size), stringResource(R.string.merge_text), stringResource(R.string.merge), close) {
            // Oldest first, as they were scanned.
            vm.merge(docs.filter { it.id in chosen }.sortedBy { it.created }.map { it.id }); chosen = emptySet()
        }
        "move" -> MoveDialog(vm, chosen, close) { chosen = emptySet() }
        "import" -> ChoiceDialog(Choice(stringResource(R.string.import_file), listOf(stringResource(R.string.import_photos), stringResource(R.string.import_pdf)), -1) { i ->
            if (i == 0) { vm.importInto = null; host.pickImages() } else { vm.startTool(ToolKind.SPLIT, asDocument = true); host.pickPdf(false) }
        }, close)
    }
}

@Composable
fun MoveDialog(vm: AppVM, ids: Set<String>, close: () -> Unit, done: () -> Unit = {}) {
    val folders by vm.store.folders.collectAsState()
    var fresh by remember { mutableStateOf(false) }
    fun move(f: String) { ids.forEach { id -> vm.store.edit(id, touch = false) { it.copy(folder = f) } }; done() }
    if (fresh) AskText(stringResource(R.string.folder_new), "", stringResource(R.string.ok), close) { vm.store.addFolder(it); move(vm.store.folders.value.first { f -> f.equals(it.trim(), true) }) }
    else {
        val now = ids.map { vm.store.get(it)?.folder }.distinct().singleOrNull()
        val options = listOf(stringResource(R.string.no_folder)) + folders + stringResource(R.string.folder_new_dots)
        ChoiceDialog(Choice(stringResource(R.string.move), options, if (now == null) -1 else if (now.isEmpty()) 0 else folders.indexOf(now) + 1) { i ->
            if (i == options.lastIndex) fresh = true else move(if (i == 0) "" else folders[i - 1])
        }) { if (!fresh) close() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocRow(vm: AppVM, d: Doc, query: String, chosen: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                PageImage(vm, d, d.pages[0], 300, Modifier.size(62.dp, 82.dp).clip(RoundedCornerShape(8.dp)).background(Color.White), ContentScale.Crop)
                if (chosen) Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.Center).size(30.dp).background(Color.White, RoundedCornerShape(15.dp)), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(d.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(dateText(d.modified, loc()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val pages = pluralStringResource(R.plurals.pages, d.pages.size, d.pages.size)
                Text(if (d.folder.isEmpty()) pages else "$pages · ${d.folder}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (query.isNotBlank()) Texts.snippet(d.text, query)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
