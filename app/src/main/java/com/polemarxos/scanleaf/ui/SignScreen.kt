package com.polemarxos.scanleaf.ui

import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Ink
import com.polemarxos.scanleaf.core.Placed
import com.polemarxos.scanleaf.core.Pt
import com.polemarxos.scanleaf.core.Signature
import com.polemarxos.scanleaf.data.Store
import com.polemarxos.scanleaf.scan.Pictures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun DrawScope.ink(i: Ink, at: Offset = Offset.Zero, w: Float = size.width, h: Float = size.height) = drawIntoCanvas {
    val c = it.nativeCanvas
    c.save(); c.translate(at.x, at.y); Pictures.drawInk(c, w.toInt(), h.toInt(), listOf(i)); c.restore()
}

/** A saved signature in a small box. */
@Composable
private fun SignIcon(s: Signature, color: Int, modifier: Modifier) = Canvas(modifier) {
    val a = size.width / size.height
    val w = if (s.aspect > a) 0.86f else 0.86f * s.aspect / a
    ink(Placed(s, 0.5f, 0.5f, w, 0f, color).ink(a))
}

@Composable
fun SignScreen(vm: AppVM, doc: String, page: String, startPad: Boolean = false) {
    val d = vm.store.get(doc); val p = d?.page(page)
    if (d == null || p == null) { LaunchedEffect(Unit) { vm.back() }; return }
    val saved by vm.store.signs.collectAsState()
    val placed = remember { mutableStateListOf<Placed>().apply { addAll(p.signs) } }
    var on by remember { mutableStateOf(placed.lastIndex) }
    var pad by remember { mutableStateOf(startPad || (saved.isEmpty() && placed.isEmpty())) }
    var drop by remember { mutableStateOf<Signature?>(null) }
    var bmp by remember { mutableStateOf(Pictures.cached(d.copy(), p.copy(signs = emptyList()), 1600)) }
    LaunchedEffect(Unit) { bmp = withContext(Dispatchers.IO) { Pictures.thumb(vm.store, d, p.copy(signs = emptyList()), 1600) } }
    fun add(s: Signature) { placed += Placed(s, 0.62f, 0.82f, if (s.aspect > 1.2f) 0.32f else 0.2f, 0f, placed.lastOrNull()?.color ?: Placed.BLUE); on = placed.lastIndex }

    Scaffold(topBar = {
        Bar(stringResource(R.string.signature), { vm.back() }) {
            IconButton(onClick = { vm.sign(doc, page, placed.toList()); vm.back() }) { Icon(Icons.Default.Check, stringResource(R.string.done), tint = MaterialTheme.colorScheme.primary) }
        }
    }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.navPad().padding(vertical = 8.dp)) {
                val now = placed.getOrNull(on)
                if (now != null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((col, name) in listOf(Placed.BLUE to R.string.blue, Placed.BLACK to R.string.black)) {
                        val label = stringResource(name)
                        Box(Modifier.size(34.dp).border(if (now.color == col) 3.dp else 0.dp, if (now.color == col) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape).padding(5.dp).clip(CircleShape).background(Color(col))
                            .clickable { placed[on] = now.copy(color = col) }.semantics { contentDescription = label })
                    }
                    val label = stringResource(R.string.size)
                    Slider(now.width, { placed[on] = placed[on].copy(width = it) }, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = 0.08f..0.9f)
                    IconButton(onClick = { placed.removeAt(on); on = placed.lastIndex }) { Icon(Icons.Default.Delete, stringResource(R.string.remove)) }
                }
                Text(stringResource(if (now == null) R.string.sign_pick else R.string.sign_move), Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Column(Modifier.size(96.dp, 64.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer).clickable { pad = true }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            FitText(stringResource(R.string.sign_new), MaterialTheme.colorScheme.onPrimaryContainer, 12)
                        }
                    }
                    items(saved, key = { it.id }) { s ->
                        Box(Modifier.size(120.dp, 64.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).clickable { add(s) }) {
                            SignIcon(s, Placed.BLUE, Modifier.fillMaxSize())
                            IconButton(onClick = { drop = s }, Modifier.align(Alignment.TopEnd).size(28.dp)) { Icon(Icons.Default.Cancel, stringResource(R.string.delete), Modifier.size(18.dp), tint = Color(0xFF8A948F)) }
                        }
                    }
                }
            }
        }
    }) { inner ->
        BoxWithConstraints(Modifier.padding(inner).fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
            val a = p.aspect
            val w = minOf(maxWidth, maxHeight * a)
            val b = bmp
            if (b == null) CircularProgressIndicator() else Box(Modifier.size(w, w / a)) {
                Image(b.asImageBitmap(), null, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        // The signature under the finger becomes the one that moves.
                        val f = awaitFirstDown(requireUnconsumed = false).position
                        val hit = placed.indices.lastOrNull { i ->
                            val s = placed[i]
                            val r = maxOf(s.width * size.width / 2, 40.dp.toPx())
                            (Offset(s.x * size.width, s.y * size.height) - f).getDistance() < r
                        }
                        if (hit != null) on = hit
                    }
                }.pointerInput(Unit) {
                    detectTransformGestures { _, by, zoom, turn ->
                        placed.getOrNull(on)?.let { s ->
                            placed[on] = s.copy(x = (s.x + by.x / size.width).coerceIn(0f, 1f), y = (s.y + by.y / size.height).coerceIn(0f, 1f), width = (s.width * zoom).coerceIn(0.08f, 0.9f), angle = s.angle + turn)
                        }
                    }
                }) {
                    placed.forEachIndexed { i, s ->
                        ink(s.ink(size.width / size.height))
                        if (i == on) {
                            val bw = s.width * size.width * 1.08f; val bh = s.width * size.width / s.sign.aspect * 1.12f
                            val c = Offset(s.x * size.width, s.y * size.height)
                            rotate(s.angle, c) { drawRoundRect(Color(0xFF0B7A53), c - Offset(bw / 2, bh / 2), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
                                androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 9f)))) }
                        }
                    }
                }
            }
        }
    }
    if (pad) SignPad({ pad = false }) { s -> vm.store.addSign(s); add(s); pad = false }
    drop?.let { s -> Ask(stringResource(R.string.sign_delete_q), stringResource(R.string.sign_delete_text), stringResource(R.string.delete), { drop = null }, true) { vm.store.deleteSign(s.id) } }
}

@Composable
fun SignPad(close: () -> Unit, start: List<List<Pt>> = emptyList(), onSave: (Signature) -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    val lines = remember { mutableStateListOf<List<Pt>>().apply { addAll(start) } }
    Surface(Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.sign_new), style = MaterialTheme.typography.titleLarge)
            Box(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))) {
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        val f = awaitFirstDown(); f.consume()
                        lines += listOf(Pt(f.position.x, f.position.y))
                        drag(f.id) { e ->
                            e.consume()
                            val l = lines.last(); val pts = e.historical.map { Pt(it.position.x, it.position.y) } + Pt(e.position.x, e.position.y)
                            // Points closer than 2 px only make the line shaky.
                            var out = l; for (q in pts) if (out.last().dist(q) > 2f) out = out + q
                            lines[lines.lastIndex] = out
                        }
                    }
                }) {
                    drawLine(Color(0xFFD5DDD9), Offset(size.width * 0.08f, size.height * 0.74f), Offset(size.width * 0.92f, size.height * 0.74f), 1.dp.toPx())
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND; color = Placed.BLUE; strokeWidth = 3.dp.toPx() }
                    drawIntoCanvas { c -> for (l in lines) c.nativeCanvas.drawPath(Pictures.path(l.map { PointF(it.x, it.y) }), paint) }
                }
                if (lines.isEmpty()) Text(stringResource(R.string.sign_here), Modifier.align(Alignment.Center), color = Color(0xFF8A948F))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ if (lines.isEmpty()) close() else lines.clear() }, Modifier.weight(1f)) { FitText(stringResource(if (lines.isEmpty()) R.string.cancel else R.string.clear), androidx.compose.material3.LocalContentColor.current, 14) }
                Button({ Placed.fromDrawing(Store.newId(), lines.toList())?.let(onSave) }, Modifier.weight(1f), enabled = lines.isNotEmpty()) { FitText(stringResource(R.string.save), androidx.compose.material3.LocalContentColor.current, 14) }
            }
        }
    }
}
