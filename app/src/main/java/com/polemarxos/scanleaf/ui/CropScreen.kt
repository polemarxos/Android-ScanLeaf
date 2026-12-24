package com.polemarxos.scanleaf.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Pt
import com.polemarxos.scanleaf.core.Quad
import kotlinx.coroutines.launch

@Composable
fun CropScreen(vm: AppVM, doc: String, page: String) {
    val p = vm.store.get(doc)?.page(page) ?: run { LaunchedEffect(Unit) { vm.back() }; return }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(page) { photo = vm.photo(doc, page) }
    CropFrame(vm, stringResource(R.string.crop), null, photo, p.quad, { vm.back() }) { q ->
        vm.back(); vm.change(doc, listOf(page)) { it.copy(quad = q) }
    }
}

/** Both sides of a card, one after the other, then the A4 page. */
@Composable
fun CardCropScreen(vm: AppVM) {
    val sides = remember { vm.card.toList() }
    var i by remember { mutableStateOf(0) }
    val quads = remember { sides.map { it.quad }.toMutableList() }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(i) { photo = null; photo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { com.polemarxos.scanleaf.scan.Pictures.decode(sides[i].photo, 1600) }.getOrNull() } }
    if (sides.isEmpty()) { LaunchedEffect(Unit) { vm.back() }; return }
    androidx.compose.runtime.key(i) {
        CropFrame(vm, stringResource(if (i == 0) R.string.card_front else R.string.card_back), stringResource(R.string.card_crop_text), photo, quads[i], {
            if (i > 0) i-- else { vm.card.clear(); vm.back() }
        }) { q ->
            quads[i] = q
            if (i < sides.lastIndex) i++ else vm.finishCard(sides.mapIndexed { k, s -> s.copy(quad = quads[k]) })
        }
    }
}

@Composable
private fun CropFrame(vm: AppVM, title: String, text: String?, photo: Bitmap?, start: Quad, onBack: () -> Unit, onDone: (Quad) -> Unit) {
    var q by remember { mutableStateOf(start) }
    val scope = rememberCoroutineScope()
    androidx.activity.compose.BackHandler(onBack = onBack)
    Scaffold(topBar = { Bar(title, onBack) }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).navPad()) {
                BarButton(Icons.Default.AutoFixHigh, stringResource(R.string.find_edges), photo != null) {
                    scope.launch { val f = vm.findPage(photo!!); if (f != null) q = f else vm.say(R.string.no_edges) }
                }
                BarButton(Icons.Default.CropFree, stringResource(R.string.whole_photo)) { q = Quad.FULL }
                BarButton(Icons.Default.Check, stringResource(R.string.done), photo != null, MaterialTheme.colorScheme.primary) { onDone(q) }
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (text != null) Text(text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (photo == null) CircularProgressIndicator() else CropEditor(photo, q) { q = it }
            }
        }
    }
}

/** Corners and sides that can be moved, with a magnifier next to the finger. */
@Composable
fun CropEditor(photo: Bitmap, quad: Quad, held: Int = -1, onChange: (Quad) -> Unit) {
    val img = remember(photo) { photo.asImageBitmap() }
    val now by rememberUpdatedState(quad)
    val change by rememberUpdatedState(onChange)
    var grip by remember { mutableStateOf(held) }
    val margin = with(LocalDensity.current) { 26.dp.toPx() }
    val near = with(LocalDensity.current) { 44.dp.toPx() }
    fun frame(w: Float, h: Float): Rect {
        val s = minOf((w - 2 * margin) / photo.width, (h - 2 * margin) / photo.height)
        val iw = photo.width * s; val ih = photo.height * s
        return Rect(Offset((w - iw) / 2, (h - ih) / 2), Size(iw, ih))
    }
    Canvas(Modifier.fillMaxSize().pointerInput(photo) {
        awaitEachGesture {
            val r = frame(size.width.toFloat(), size.height.toFloat())
            val down = awaitFirstDown()
            fun at(p: Pt) = Offset(r.left + p.x * r.width, r.top + p.y * r.height)
            val c = now.points.map { at(it) }
            val handles = c + List(4) { (c[it] + c[(it + 1) % 4]) / 2f }
            val best = handles.indices.minByOrNull { (handles[it] - down.position).getDistance() - if (it < 4) near * 0.25f else 0f }!!
            if ((handles[best] - down.position).getDistance() > near) return@awaitEachGesture
            down.consume(); grip = best
            drag(down.id) { ev ->
                val dx = (ev.position.x - ev.previousPosition.x) / r.width; val dy = (ev.position.y - ev.previousPosition.y) / r.height
                ev.consume()
                val pts = now.points.toMutableList()
                fun move(i: Int) { pts[i] = Pt((pts[i].x + dx).coerceIn(0f, 1f), (pts[i].y + dy).coerceIn(0f, 1f)) }
                if (best < 4) move(best) else { move(best - 4); move((best - 3) % 4) }
                val n = Quad.of(pts)
                if (n.isConvex() && n.area() > 0.004f) change(n)
            }
            grip = -1
        }
    }) {
        val r = frame(size.width, size.height)
        drawImage(img, dstOffset = IntOffset(r.left.toInt(), r.top.toInt()), dstSize = IntSize(r.width.toInt(), r.height.toInt()))
        val c = quad.points.map { Offset(r.left + it.x * r.width, r.top + it.y * r.height) }
        val line = Path().apply { c.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }; close() }
        val outside = Path().apply { addRect(r); addPath(line); fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd }
        drawPath(outside, Color.Black.copy(alpha = 0.45f))
        drawPath(line, Mint, style = Stroke(2.5.dp.toPx()))
        for (i in 0..3) {
            val m = (c[i] + c[(i + 1) % 4]) / 2f
            drawCircle(Color.White, 7.dp.toPx(), m); drawCircle(Color(0xFF0B7A53), 7.dp.toPx(), m, style = Stroke(2.dp.toPx()))
        }
        for (o in c) { drawCircle(Color.White, 11.dp.toPx(), o); drawCircle(Color(0xFF0B7A53), 11.dp.toPx(), o, style = Stroke(3.dp.toPx())) }
        if (grip in 0..3) {
            // The place under the finger, three times bigger, in the corner away from it.
            val rad = 56.dp.toPx(); val pad = 10.dp.toPx()
            val at = c[grip]
            val mid = Offset(if (at.x < size.width / 2) size.width - rad - pad else rad + pad, rad + pad)
            val circle = Path().apply { addOval(Rect(mid, rad)) }
            clipPath(circle) {
                drawRect(Color.Black, mid - Offset(rad, rad), Size(rad * 2, rad * 2))
                val z = 3f
                val left = mid.x - quad.points[grip].x * r.width * z; val top = mid.y - quad.points[grip].y * r.height * z
                drawImage(img, dstOffset = IntOffset(left.toInt(), top.toInt()), dstSize = IntSize((r.width * z).toInt(), (r.height * z).toInt()))
                val big = Path().apply { quad.points.forEachIndexed { i, p -> val x = left + p.x * r.width * z; val y = top + p.y * r.height * z; if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }
                drawPath(big, Mint, style = Stroke(2.dp.toPx()))
            }
            drawCircle(Color.White, rad, mid, style = Stroke(3.dp.toPx()))
        }
    }
}
