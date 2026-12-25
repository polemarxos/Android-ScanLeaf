package com.polemarxos.scanleaf.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Filter

fun filterName(f: Filter) = when (f) {
    Filter.ORIGINAL -> R.string.fl_original; Filter.NO_SHADOWS -> R.string.fl_shadows; Filter.CLEAN -> R.string.fl_clean; Filter.ENHANCED -> R.string.fl_enhanced; Filter.GRAY -> R.string.fl_gray; Filter.BW -> R.string.fl_bw
}

@Composable
fun PageScreen(vm: AppVM, doc: String, page: String) {
    val docs by vm.store.docs.collectAsState()
    val d = docs.firstOrNull { it.id == doc }
    if (d == null || d.pages.isEmpty()) { LaunchedEffect(Unit) { vm.back() }; return }
    // Not rememberPagerState: that one comes back to the page seen last time, whichever picture was tapped now.
    val count by rememberUpdatedState(d.pages.size)
    val pager = remember { PagerState(d.pages.indexOfFirst { it.id == page }.coerceAtLeast(0)) { count } }
    val p = d.pages[pager.currentPage.coerceIn(d.pages.indices)]
    // Coming back from the crop or signature screen shows the same page.
    LaunchedEffect(p.id) { val i = vm.stack.lastIndex; if (vm.stack[i] is Screen.PageView) vm.stack[i] = Screen.PageView(doc, p.id) }
    var ask by remember { mutableStateOf(false) }
    var split by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var looks by remember(p.id, p.quad, p.rotation) { mutableStateOf<List<Pair<Filter, Bitmap>>>(emptyList()) }
    LaunchedEffect(p.id, p.quad, p.rotation) { if (p.rev > 0) looks = vm.previews(doc, p) }
    var zoomed by remember { mutableStateOf(false) }
    val busy = p.id in vm.working

    Scaffold(topBar = {
        Bar(stringResource(R.string.page_of, pager.currentPage + 1, d.pages.size), { vm.back() }) {
            run {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.find_page)) }, { menu = false; vm.findAgain(doc, listOf(p.id)) }, enabled = !busy)
                    if (d.pages.size > 1) DropdownMenuItem({ Text(stringResource(R.string.find_all)) }, { menu = false; vm.findAgain(doc, d.pages.map { it.id }) }, enabled = vm.working.isEmpty())
                    DropdownMenuItem({ Text(stringResource(R.string.split_page)) }, { menu = false; if (p.signs.isEmpty()) vm.splitPage(doc, p.id) else split = true }, enabled = !busy)
                    val cleaned = vm.store.before(doc, p.id).exists()
                    if (!cleaned) DropdownMenuItem({ Text(stringResource(R.string.glare_page)) }, { menu = false; vm.removeGlare(doc, p.id) }, enabled = !busy)
                    DropdownMenuItem({ Text(stringResource(R.string.glare_more)) }, { menu = false; vm.startGlare(doc, p.id) }, enabled = !busy)
                    if (cleaned) DropdownMenuItem({ Text(stringResource(R.string.glare_undo)) }, { menu = false; vm.undoGlare(doc, p.id) }, enabled = !busy)
                    DropdownMenuItem({ Text(stringResource(R.string.flat_page)) }, { menu = false; vm.change(doc, listOf(p.id)) { it.copy(flat = !p.flat) } }, enabled = !busy, trailingIcon = { if (p.flat) Icon(Icons.Default.Check, stringResource(R.string.on)) })
                    if (d.pages.size > 1) DropdownMenuItem({ Text(stringResource(R.string.flat_all)) }, { menu = false; vm.change(doc, d.pages.map { it.id }) { it.copy(flat = true) } })
                    if (d.pages.size > 1) DropdownMenuItem({ Text(stringResource(R.string.filter_all, stringResource(filterName(p.filter)))) }, { menu = false; vm.change(doc, d.pages.map { it.id }) { it.copy(filter = p.filter) } })
                }
            }
        }
    }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.navPad()) {
                LazyRow(Modifier.fillMaxWidth().height(116.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(Filter.entries) { f ->
                        val on = p.filter == f
                        Column(Modifier.width(74.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = !busy) { vm.change(doc, listOf(p.id)) { it.copy(filter = f) } }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(62.dp, 74.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFDDE4E0)).then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier)) {
                                looks.firstOrNull { it.first == f }?.let { Image(it.second.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            }
                            FitText(stringResource(filterName(f)), if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, 11)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    BarButton(Icons.Default.Crop, stringResource(R.string.crop), !busy) { vm.open(Screen.Crop(doc, p.id)) }
                    BarButton(Icons.AutoMirrored.Filled.RotateRight, stringResource(R.string.rotate), !busy) { vm.rotate(doc, p.id) }
                    BarButton(Icons.Default.Draw, stringResource(R.string.signature), !busy) { vm.open(Screen.Sign(doc, p.id)) }
                    BarButton(Icons.Default.Delete, stringResource(R.string.delete)) { ask = true }
                }
            }
        }
    }) { pad ->
        HorizontalPager(pager, Modifier.padding(pad).fillMaxSize().clipToBounds(), userScrollEnabled = !zoomed, key = { d.pages.getOrNull(it)?.id ?: it }) { i ->
            d.pages.getOrNull(i)?.let { x -> Zoom(x.id, onZoom = { if (i == pager.currentPage) zoomed = it }) { PageImage(vm, d, x, 2200, Modifier.fillMaxSize().padding(14.dp)) } }
        }
    }
    if (split) Ask(stringResource(R.string.split_page), stringResource(R.string.split_signs), stringResource(R.string.split_do), { split = false }) { vm.splitPage(doc, p.id) }
    if (ask) Ask(pluralStringResource(R.plurals.delete_pages, 1, 1), stringResource(R.string.no_undo), stringResource(R.string.delete), { ask = false }, true) { vm.deletePages(doc, setOf(p.id)) }
}

/** Pinch or double tap to look closer. */
@Composable
private fun Zoom(key: Any, onZoom: (Boolean) -> Unit, content: @Composable () -> Unit) {
    var z by remember(key) { mutableStateOf(1f) }
    var o by remember(key) { mutableStateOf(Offset.Zero) }
    fun set(nz: Float, no: Offset, w: Float, h: Float) {
        z = nz.coerceIn(1f, 6f)
        val mx = w * (z - 1) / 2; val my = h * (z - 1) / 2
        o = Offset(no.x.coerceIn(-mx, mx), no.y.coerceIn(-my, my)); onZoom(z > 1.01f)
    }
    Box(Modifier.fillMaxSize().pointerInput(key) {
        detectTapGestures(onDoubleTap = { at -> val m = Offset(size.width / 2f, size.height / 2f); if (z > 1.01f) set(1f, Offset.Zero, 1f, 1f) else set(2.6f, (m - at) * 1.6f, size.width.toFloat(), size.height.toFloat()) })
    }.pointerInput(key) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val e = awaitPointerEvent()
                val fingers = e.changes.count { it.pressed }
                if (fingers > 1 || z > 1.01f) {
                    val by = e.calculateZoom(); val m = Offset(size.width / 2f, size.height / 2f)
                    val c = if (fingers > 1) e.calculateCentroid() - m else Offset.Zero
                    set(z * by, (o - c) * by + c + e.calculatePan(), size.width.toFloat(), size.height.toFloat())
                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (e.changes.any { it.pressed })
        }
    }) { Box(Modifier.fillMaxSize().graphicsLayer { scaleX = z; scaleY = z; translationX = o.x; translationY = o.y }) { content() } }
}
