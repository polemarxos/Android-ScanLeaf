package com.polemarxos.scanleaf.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.scan.Langs

@Composable
fun TextScreen(vm: AppVM, host: Host, id: String) {
    val docs by vm.store.docs.collectAsState()
    val have by Langs.installed.collectAsState()
    val d = docs.firstOrNull { it.id == id } ?: run { LaunchedEffect(Unit) { vm.back() }; return }
    LaunchedEffect(have) { if (have.isNotEmpty()) vm.read(id) }
    Scaffold(topBar = {
        Bar(stringResource(R.string.text), { vm.back() }) {
            if (have.isNotEmpty()) IconButton(onClick = { vm.read(id, again = true) }) { Icon(Icons.Default.Refresh, stringResource(R.string.read_again)) }
            val ok = d.text.isNotBlank()
            IconButton(onClick = { host.copy(d.text) }, enabled = ok) { Icon(Icons.Default.ContentCopy, stringResource(R.string.copy)) }
            IconButton(onClick = { host.shareText(d.text) }, enabled = ok) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
        }
    }) { pad ->
        if (have.isEmpty()) GetLanguages(vm, id, Modifier.padding(pad))
        else LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(d.pages, key = { _, p -> p.id }) { i, p ->
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.page_n, i + 1), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        val t = p.text
                        when {
                            p.id in vm.reading -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text(stringResource(R.string.reading), Modifier.padding(start = 12.dp)) }
                            t.isNullOrBlank() -> Text(stringResource(if (t == null) R.string.not_read else R.string.no_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else -> SelectionContainer { Text(t) }
                        }
                    }
                }
            }
        }
    }
}

/** First use: Greek and English in one tap, or a choice from the list. */
@Composable
private fun GetLanguages(vm: AppVM, doc: String, modifier: Modifier) = EmptyState(Icons.Default.Translate, stringResource(R.string.lang_first), stringResource(R.string.lang_first_text), modifier) {
    val two = Langs.all.take(2)
    if (vm.loading.isNotEmpty()) {
        LinearProgressIndicator({ val done = two.sumOf { l -> (if (l.code in Langs.installed.value) 1f else vm.loading[l.code] ?: 0f).toDouble() * l.size }; (done / two.sumOf { it.size }).toFloat() }, Modifier.fillMaxWidth())
        Text(stringResource(R.string.downloading))
    } else {
        Button(onClick = { vm.getLanguages(two.map { it.code }, doc) }) { Text(stringResource(R.string.lang_get, vm.fileSize(two.sumOf { it.size })), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        TextButton(onClick = { vm.open(Screen.Languages) }) { Text(stringResource(R.string.lang_other)) }
    }
}

@Composable
fun LanguagesScreen(vm: AppVM) {
    val have by Langs.installed.collectAsState()
    var drop by remember { mutableStateOf<String?>(null) }
    val l = loc()
    val shown = remember(l) { Langs.all.take(2) + Langs.all.drop(2).sortedBy { java.text.Collator.getInstance(l).getCollationKey(it.name(l)) } }
    Scaffold(topBar = { Bar(stringResource(R.string.languages), { vm.back() }) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            item { Text(stringResource(R.string.languages_text), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(shown, key = { it.code }) { x ->
                val on = x.code in have; val part = vm.loading[x.code]
                Row(Modifier.fillMaxWidth().clickable(enabled = part == null) { if (on) drop = x.code else vm.getLanguages(listOf(x.code)) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(x.name(l), style = MaterialTheme.typography.bodyLarge, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                        if (part != null) LinearProgressIndicator({ part }, Modifier.fillMaxWidth().padding(top = 6.dp, end = 16.dp))
                        else Text(vm.fileSize(x.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (on) { Icon(Icons.Default.CheckCircle, stringResource(R.string.installed), Modifier.padding(end = 14.dp), tint = MaterialTheme.colorScheme.primary); Icon(Icons.Default.Delete, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    else if (part == null) Icon(Icons.Default.Download, stringResource(R.string.download), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    drop?.let { code -> Ask(stringResource(R.string.lang_delete_q, Langs.all.first { it.code == code }.name(l)), null, stringResource(R.string.delete), { drop = null }, true) { Langs.delete(code) } }
}
