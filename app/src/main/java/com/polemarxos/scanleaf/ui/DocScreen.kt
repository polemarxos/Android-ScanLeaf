package com.polemarxos.scanleaf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Paper
import com.polemarxos.scanleaf.data.Doc
import com.polemarxos.scanleaf.data.PdfSize
import com.polemarxos.scanleaf.data.Prefs

fun Modifier.navPad() = this.navigationBarsPadding()

@Composable
fun DocScreen(vm: AppVM, host: Host, id: String, startSelection: Set<String>? = null, startAsk: String? = null) {
    val docs by vm.store.docs.collectAsState()
    val d = docs.firstOrNull { it.id == id } ?: run { LaunchedEffect(Unit) { if ((vm.top as? Screen.Document)?.doc == id) vm.back() }; return }
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(startAsk) }
    /** Null = not choosing. */
    var chosen by remember { mutableStateOf(startSelection) }
    // The order while a page is being dragged; written when the finger lifts.
    var order by remember(d.pages) { mutableStateOf(d.pages) }
    var held by remember { mutableStateOf<String?>(null) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    val grid = rememberLazyGridState()
    BackHandler(chosen != null) { chosen = null }

    Scaffold(topBar = {
        val sel = chosen
        if (sel == null) Bar(d.title, { vm.back() }, { ask = "rename" }) {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
            DropdownMenu(menu, { menu = false }) {
                @Composable fun item(t: Int, f: () -> Unit) = DropdownMenuItem({ Text(stringResource(t)) }, { menu = false; f() })
                item(R.string.rename) { ask = "rename" }
                item(R.string.move) { ask = "move" }
                item(R.string.choose_pages) { chosen = emptySet() }
                item(R.string.add_photos) { vm.importInto = id; host.pickImages() }
                item(R.string.delete_doc) { ask = "delete" }
            }
        } else Bar(pluralStringResource(R.plurals.selected, sel.size, sel.size), { chosen = null }) {
            IconButton(onClick = { ask = "extract" }, enabled = sel.isNotEmpty() && sel.size < d.pages.size) { Icon(Icons.Default.ContentCut, stringResource(R.string.extract)) }
            IconButton(onClick = { ask = "deletePages" }, enabled = sel.isNotEmpty()) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
        }
    }, bottomBar = {
        if (chosen == null) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().navPad().padding(horizontal = 8.dp)) {
                BarButton(Icons.Default.AddAPhoto, stringResource(R.string.add_page)) { vm.startCamera(id) }
                BarButton(Icons.Default.TextFields, stringResource(R.string.text)) { vm.open(Screen.TextView(id)) }
                BarButton(Icons.Default.IosShare, stringResource(R.string.export), tint = MaterialTheme.colorScheme.primary) { ask = "export" }
            }
        }
    }) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(140.dp), Modifier.padding(pad).fillMaxSize().pointerInput(d.id, d.pages, chosen != null) {
            if (chosen != null) return@pointerInput
            detectDragGesturesAfterLongPress(
                onDragStart = { at ->
                    held = grid.layoutInfo.visibleItemsInfo.firstOrNull { i -> val o = i.offset.toOffset(); at.x in o.x..(o.x + i.size.width) && at.y in o.y..(o.y + i.size.height) }?.key as? String
                    shift = Offset.Zero
                },
                onDrag = { ev, by ->
                    ev.consume(); shift += by
                    val info = grid.layoutInfo.visibleItemsInfo
                    val me = info.firstOrNull { it.key == held }
                    if (me != null) {
                        val mid = me.offset.toOffset() + shift + Offset(me.size.width / 2f, me.size.height / 2f)
                        val over = info.firstOrNull { i -> i.key != held && i.key is String && order.any { it.id == i.key } && mid.x in i.offset.x.toFloat()..(i.offset.x + i.size.width).toFloat() && mid.y in i.offset.y.toFloat()..(i.offset.y + i.size.height).toFloat() }
                        if (over != null) {
                            val from = order.indexOfFirst { it.id == held }; val to = order.indexOfFirst { it.id == over.key }
                            if (from >= 0 && to >= 0) {
                                order = order.toMutableList().also { it.add(to, it.removeAt(from)) }
                                shift += me.offset.toOffset() - over.offset.toOffset()
                            }
                        }
                    }
                },
                onDragEnd = { val ids = order.map { it.id }; held = null; shift = Offset.Zero; vm.store.edit(id) { doc -> doc.copy(pages = doc.pages.sortedBy { ids.indexOf(it.id).let { i -> if (i < 0) 9999 else i } }) } },
                onDragCancel = { held = null; shift = Offset.Zero; order = d.pages },
            )
        }, state = grid, contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(order, key = { _, p -> p.id }) { i, p ->
                val on = chosen?.contains(p.id) == true
                val lifted = held == p.id
                val name = stringResource(R.string.page_of, i + 1, order.size)
                Column(Modifier.zIndex(if (lifted) 1f else 0f).then(if (lifted) Modifier else Modifier.animateItem())
                    .graphicsLayer { if (lifted) { translationX = shift.x; translationY = shift.y; scaleX = 1.04f; scaleY = 1.04f } }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().aspectRatio(0.72f).shadow(if (lifted) 10.dp else 2.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE9EEEB))
                        .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)
                        .semantics { contentDescription = name; if (chosen != null) selected = on }
                        .clickable { val s = chosen; if (s != null) chosen = if (on) s - p.id else s + p.id else if (p.rev > 0) vm.open(Screen.PageView(id, p.id)) }) {
                        PageImage(vm, d, p, 520, Modifier.fillMaxSize())
                        if (on) Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).background(Color.White, CircleShape), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text("${i + 1}", Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (d.pages.size > 1 && chosen == null) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.drag_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    val close = { ask = null }
    val sel = chosen.orEmpty()
    when (ask) {
        "rename" -> AskText(stringResource(R.string.rename), d.title, stringResource(R.string.ok), close) { t -> vm.store.edit(id) { it.copy(title = t) } }
        "move" -> MoveDialog(vm, setOf(id), close)
        "delete" -> Ask(stringResource(R.string.delete_doc_q), stringResource(R.string.no_undo), stringResource(R.string.delete), close, true) { vm.deleteDocs(setOf(id)) }
        "deletePages" -> Ask(pluralStringResource(R.plurals.delete_pages, sel.size, sel.size), stringResource(R.string.no_undo), stringResource(R.string.delete), close, true) { vm.deletePages(id, sel); chosen = null }
        "extract" -> Ask(pluralStringResource(R.plurals.extract_pages, sel.size, sel.size), stringResource(R.string.extract_text), stringResource(R.string.move_do), close) { vm.extract(id, sel); chosen = null }
        "export" -> ExportDialog(vm, host, d, close)
    }
}

@Composable
fun ExportDialog(vm: AppVM, host: Host, d: Doc, close: () -> Unit) {
    val s by Prefs.flow.collectAsState()
    var format by remember { mutableStateOf(Format.PDF) }
    var lock by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    val unread = d.pages.count { it.text == null }
    fun go(share: Boolean) { close(); vm.export(vm.store.get(d.id) ?: d, format, s.paper, s.size, if (lock && format == Format.PDF) password else "", share, host) }
    val ready = !(lock && format == Format.PDF && password.isEmpty()) && !(format == Format.TEXT && d.text.isBlank())
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.export)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Chips(null, Format.entries, format, { stringResource(when (it) { Format.PDF -> R.string.f_pdf; Format.JPG -> R.string.f_jpg; Format.TEXT -> R.string.f_text }) }) { format = it }
            if (format != Format.TEXT) Chips(stringResource(R.string.quality), PdfSize.entries, s.size, { stringResource(sizeName(it)) }) { v -> Prefs.update { it.copy(size = v) } }
            if (format == Format.PDF) {
                Chips(stringResource(R.string.paper), Paper.entries, s.paper, { stringResource(paperName(it)) }) { v -> Prefs.update { it.copy(paper = v) } }
                Row(Modifier.fillMaxWidth().clickable { lock = !lock }, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.with_password), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(lock, { lock = it })
                }
                if (lock) {
                    PasswordField(password, { password = it }, stringResource(R.string.password))
                    Text(stringResource(R.string.password_warn), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(if (unread == 0) R.string.has_text else R.string.has_no_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (format == Format.TEXT && d.text.isBlank()) Text(stringResource(R.string.read_first), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.save_where), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { SaveShare(ready, { go(false) }, { go(true) }) })
}

@Composable
fun SaveShare(ready: Boolean, onSave: () -> Unit, onShare: () -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OutlinedButton(onSave, Modifier.weight(1f), ready, contentPadding = PaddingValues(horizontal = 8.dp)) { Icon(Icons.Default.Save, null, Modifier.size(18.dp)); FitText(stringResource(R.string.save), androidx.compose.material3.LocalContentColor.current, 14, Modifier.padding(start = 6.dp, bottom = 3.dp)) }
    Button(onShare, Modifier.weight(1f), ready, contentPadding = PaddingValues(horizontal = 8.dp)) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); FitText(stringResource(R.string.share), androidx.compose.material3.LocalContentColor.current, 14, Modifier.padding(start = 6.dp, bottom = 3.dp)) }
}

fun sizeName(s: PdfSize) = when (s) { PdfSize.FULL -> R.string.q_full; PdfSize.MEDIUM -> R.string.q_medium; PdfSize.SMALL -> R.string.q_small }
fun paperName(p: Paper) = when (p) { Paper.A4 -> R.string.p_a4; Paper.LETTER -> R.string.p_letter; Paper.FIT -> R.string.p_fit }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun <T> Chips(title: String?, all: List<T>, now: T, name: @Composable (T) -> String, pick: (T) -> Unit) = Column {
    if (title != null) Text(title, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (x in all) FilterChip(x == now, { pick(x) }, { Text(name(x)) }) }
}

