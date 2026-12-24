package com.polemarxos.scanleaf.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flare
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.AutoShutter
import com.polemarxos.scanleaf.core.Detector
import com.polemarxos.scanleaf.core.Filters
import com.polemarxos.scanleaf.core.Img
import com.polemarxos.scanleaf.core.Picker
import com.polemarxos.scanleaf.core.Pt
import com.polemarxos.scanleaf.core.Quad
import com.polemarxos.scanleaf.core.Steady
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.Store
import com.polemarxos.scanleaf.scan.Pictures
import com.polemarxos.scanleaf.scan.toImg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** What the live picture shows and what the buttons do. Without a real camera in tests. */
class CameraState {
    var quads by mutableStateOf<List<Quad>>(emptyList())
    var hold by mutableStateOf(0f)
    var torch by mutableStateOf(false)
    var hasTorch by mutableStateOf(true)
    var shooting by mutableStateOf(false)
    /** The outline was chosen by tapping. */
    var picked by mutableStateOf(false)
    var shoot: () -> Unit = {}
    /** Focuses first and keeps the sharper of two photos. */
    var shootCalm: () -> Unit = {}
}

@Composable
fun CameraScreen(vm: AppVM, host: Host) {
    val c = LocalContext.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; asked = true }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    val state = remember { CameraState() }
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    CameraControls(vm, host, state) {
        if (allowed) LiveCamera(vm, state)
        else if (asked) Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Default.NoPhotography, null, Modifier.size(44.dp), tint = Color.White)
            Text(stringResource(R.string.camera_needed), color = Color.White, textAlign = TextAlign.Center)
            // After a second "no" Android stops asking: only the phone's settings can allow it.
            Button(onClick = { if ((c as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true) ask.launch(Manifest.permission.CAMERA) else host.openSettings() }) { Text(stringResource(R.string.allow_camera)) }
        }
    }
    // Back from the phone's settings.
    val life = LocalLifecycleOwner.current
    DisposableEffect(life) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) allowed = ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        }
        life.lifecycle.addObserver(o); onDispose { life.lifecycle.removeObserver(o) }
    }
}

@Composable
fun CameraControls(vm: AppVM, host: Host, st: CameraState, preview: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val s by Prefs.flow.collectAsState()
    val done = { if (vm.mode == Mode.CARD && vm.card.isNotEmpty()) vm.openCardCrop() else vm.finishCamera() }
    BackHandler { if (vm.mode == Mode.CARD && vm.card.isNotEmpty()) vm.card.clear() else vm.finishCamera() }
    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding(), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.finishCamera() }) { Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(stringResource(if (s.autoShoot) R.string.auto_on else R.string.auto_off), Modifier.clip(RoundedCornerShape(18.dp))
                    .background(if (s.autoShoot) Mint else Color(0xFF2E363B)).clickable(role = Role.Switch) { Prefs.update { it.copy(autoShoot = !it.autoShoot) } }
                    .padding(horizontal = 16.dp, vertical = 8.dp), color = if (s.autoShoot) Color(0xFF00351F) else Color.White, style = MaterialTheme.typography.labelLarge)
            }
            if (vm.mode != Mode.CARD && vm.glareFor == null) IconButton(onClick = { if (s.glare) vm.skipSecond(); Prefs.update { it.copy(glare = !it.glare) } }) {
                Icon(Icons.Default.Flare, stringResource(R.string.glare_two), Modifier.clip(CircleShape).background(if (s.glare) Mint else Color.Transparent).padding(4.dp), tint = if (s.glare) Color(0xFF00351F) else Color.White)
            }
            IconButton(onClick = { st.torch = !st.torch }, enabled = st.hasTorch) {
                Icon(if (st.torch) Icons.Default.FlashOn else Icons.Default.FlashOff, stringResource(R.string.light), tint = if (st.torch) Mint else Color.White.copy(alpha = if (st.hasTorch) 1f else 0.3f))
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f, fill = false).aspectRatio(3f / 4f)) {
            preview()
            Canvas(Modifier.fillMaxSize()) {
                for (q in st.quads) {
                    val p = Path().apply { q.points.forEachIndexed { i, v -> if (i == 0) moveTo(v.x * size.width, v.y * size.height) else lineTo(v.x * size.width, v.y * size.height) }; close() }
                    drawPath(p, Mint.copy(alpha = (if (st.picked) 0.30f else 0.14f) + 0.22f * st.hold))
                    if (st.picked) drawPath(p, Color.White, style = Stroke(7.dp.toPx(), join = StrokeJoin.Round))
                    drawPath(p, Mint, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
                }
                if (vm.mode == Mode.BOOK) {
                    // Where the pages will be divided; the exact fold is found in the photo.
                    val (a, b) = st.quads.firstOrNull()?.let { com.polemarxos.scanleaf.core.Book.middle(it, 3f / 4f) } ?: (Pt(0.5f, 0f) to Pt(0.5f, 1f))
                    drawLine(Color.White.copy(alpha = 0.8f), Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height), 2.dp.toPx())
                }
            }
            val hint = when {
                vm.glareFor != null -> stringResource(R.string.glare_again)
                vm.firstShot != null -> stringResource(R.string.glare_second)
                st.picked -> stringResource(R.string.picked_hint)
                s.glare && vm.mode != Mode.CARD -> stringResource(R.string.glare_first)
                vm.mode == Mode.CARD -> stringResource(if (vm.card.isEmpty()) R.string.card_front else R.string.card_back)
                vm.mode == Mode.BOOK -> stringResource(R.string.book_hint)
                st.quads.size > 1 -> pluralStringResource(R.plurals.pages, st.quads.size, st.quads.size)
                st.hold > 0f && s.autoShoot -> stringResource(R.string.hold_still)
                !s.autoShoot -> stringResource(R.string.pick_hint)
                else -> null
            }
            if (hint != null) Text(hint, Modifier.align(Alignment.TopCenter).padding(12.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 7.dp),
                color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((m, id) in listOf(Mode.CARD to R.string.mode_card, Mode.PAGE to R.string.mode_page, Mode.BOOK to R.string.mode_book)) {
                    val on = vm.mode == m
                    Text(stringResource(id), Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable(role = Role.Tab) { if (!on) { vm.skipSecond(); vm.mode = m; vm.card.clear() } }.padding(horizontal = 14.dp, vertical = 7.dp),
                        color = if (on) Mint else Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (vm.mode != Mode.CARD) IconButton(onClick = { vm.importInto = vm.cameraDoc; host.pickImages() }, Modifier.size(52.dp)) {
                        Icon(Icons.Default.AddPhotoAlternate, stringResource(R.string.import_photos), Modifier.size(30.dp), tint = Color.White)
                    }
                }
                val label = stringResource(R.string.take_photo)
                Box(Modifier.size(74.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape).background(if (st.shooting) Color.Gray else Color.White)
                    .clickable(enabled = !st.shooting, role = Role.Button) { st.shoot() }.semantics { contentDescription = label })
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    val n = if (vm.mode == Mode.CARD) vm.card.size else vm.taken
                    // The second photo can be left out.
                    if (vm.firstShot != null) androidx.compose.material3.TextButton(onClick = { vm.skipSecond() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(stringResource(R.string.skip), color = Mint, maxLines = 1, softWrap = false) }
                    else if (n > 0) Row(Modifier.clip(RoundedCornerShape(26.dp)).background(Mint).clickable(role = Role.Button, onClick = done).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, stringResource(R.string.done), Modifier.size(22.dp), tint = Color(0xFF00351F))
                        Text("$n", Modifier.padding(start = 6.dp), color = Color(0xFF00351F), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveCamera(vm: AppVM, st: CameraState) {
    val c = LocalContext.current
    val life = LocalLifecycleOwner.current
    val view = remember { PreviewView(c).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val shutter = remember { AutoShutter() }
    val picker = remember { Picker() }
    val steady = remember { Steady() }
    val steadyMode = remember { java.util.concurrent.atomic.AtomicReference(vm.mode) }
    val seen = remember { LongArray(1) }; val round = remember { IntArray(1) }
    val worker = remember { Executors.newSingleThreadExecutor() }
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setJpegQuality(95).setResolutionSelector(
            ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                .setResolutionStrategy(ResolutionStrategy(android.util.Size(4080, 3060), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()).build()
    }
    val frame = remember { arrayOfNulls<Img>(1) }
    LaunchedEffect(vm.mode) { shutter.reset(); picker.clear(); st.picked = false }
    var gaveUp by remember { mutableStateOf<File?>(null) }
    var waiting by remember { mutableStateOf<File?>(null) }
    // A camera that never answers must not leave a dead button.
    LaunchedEffect(waiting) {
        val f = waiting ?: return@LaunchedEffect
        kotlinx.coroutines.delay(15_000); gaveUp = f; waiting = null; st.shooting = false; vm.say(R.string.err_photo)
    }

    /** One photo into a file; null when it did not work. */
    suspend fun photo(): File? = kotlinx.coroutines.suspendCancellableCoroutine { go ->
        val f = File(c.cacheDir, "shot").apply { mkdirs() }.let { File(it, Store.newId() + ".jpg") }
        waiting = f
        fun end(r: File?) { if (gaveUp == f) f.delete() else waiting = null; if (go.isActive) go.resumeWith(Result.success(r)) else r?.delete() }
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), ContextCompat.getMainExecutor(c), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) = end(if (gaveUp == f) null else f)
            override fun onError(e: ImageCaptureException) { f.delete(); end(null) }
        })
    }
    fun start(calm: Boolean) {
        if (st.shooting) return
        st.shooting = true
        // Also after a press of the button: the same page is not taken again by itself.
        frame[0]?.let { shutter.shot(it) }
        val turned = when (capture.targetRotation) { Surface.ROTATION_90 -> 270; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 90; else -> 0 }
        val shown = st.quads; val chosen = st.picked
        // Not bound to this screen: a photo is kept also when the camera is closed right after the press.
        vm.viewModelScope.launch {
            try {
                if (calm && shown.isNotEmpty()) {
                    // Sharp on the page first; a phone that moves on meanwhile waits for the next steady moment.
                    val m = shown[0].points.reduce { a, b -> a + b } * 0.25f
                    val focus = runCatching { camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(view.meteringPointFactory.createPoint(m.x * view.width, m.y * view.height)).build()) }.getOrNull()
                    if (focus != null) kotlinx.coroutines.withTimeoutOrNull(1800) { while (!focus.isDone) kotlinx.coroutines.delay(40) }
                    kotlinx.coroutines.delay(150)
                    if (st.quads.firstOrNull()?.let { it.distance(shown[0]) > 0.03f } != false) { shutter.reset(); return@launch }
                }
                val live = st.quads.map { it.rotate(turned) }
                // One choice, one photo: the next page is found by itself again.
                picker.clear(); st.picked = false
                var f = photo()
                if (calm && f != null) photo()?.let { g -> val one = f!!; f = withContext(Dispatchers.Default) { sharper(one, g, live.firstOrNull()) } }
                val done = f
                if (done != null) vm.photoTaken(done, live, chosen) else if (gaveUp == null || waiting != null || st.shooting) vm.say(R.string.err_photo)
            } finally { st.shooting = false }
        }
    }
    st.shoot = { start(false) }
    st.shootCalm = { start(true) }

    DisposableEffect(life) {
        val future = ProcessCameraProvider.getInstance(c)
        var provider: ProcessCameraProvider? = null
        var closed = false
        future.addListener({
            if (closed) return@addListener
            try {
                val p = future.get(); provider = p
                val ratio = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build()
                val live = Preview.Builder().setResolutionSelector(ratio).build().also { it.surfaceProvider = view.surfaceProvider }
                val look = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                        .setResolutionStrategy(ResolutionStrategy(android.util.Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build()
                val main = ContextCompat.getMainExecutor(c)
                look.setAnalyzer(worker) { shot ->
                    val img = try { small(shot) } finally { shot.close() }
                    if (steadyMode.getAndSet(vm.mode) != vm.mode) steady.reset()
                    val pick = picker.feed(img)
                    if (pick != null) { steady.reset(); main.execute {
                        // Taken or let go in the meantime.
                        if (closed || picker.quad == null) return@execute
                        frame[0] = img; st.quads = listOf(pick)
                        if (!st.picked) { st.picked = true; shutter.reset() }
                        if (!Prefs.value.autoShoot || st.shooting || vm.firstShot != null || vm.glareFor != null) { st.hold = 0f; return@execute }
                        if (shutter.feed(pick, img, System.currentTimeMillis())) st.shootCalm()
                        st.hold = shutter.progress
                    }; return@setAnalyzer }
                    // Looking for several sheets takes longer: every third frame, and every frame while there are some.
                    val several = vm.mode == Mode.PAGE && Prefs.value.sheets
                    val now = System.currentTimeMillis()
                    val holding = now - seen[0] < 900
                    val many = if (several && (holding || round[0]++ % 3 == 0)) Detector.severalQuick(img).map { it.quad } else emptyList()
                    if (many.size > 1) seen[0] = now
                    // One frame that misses a sheet must not make the outline jump.
                    if (many.size < 2 && several && holding) return@setAnalyzer
                    val calm = steady.feed(img, many.ifEmpty { listOfNotNull(Detector.quick(img, vm.mode == Mode.BOOK)?.quad) })
                    main.execute {
                        if (closed || picker.quad != null) return@execute
                        st.picked = false
                        frame[0] = img
                        val q = calm.firstOrNull()
                        st.quads = calm
                        if (!Prefs.value.autoShoot || vm.firstShot != null || vm.glareFor != null || vm.mode == Mode.CARD && vm.card.size > 1) { st.hold = 0f; return@execute }
                        if (st.shooting) return@execute
                        if (shutter.feed(q, img, System.currentTimeMillis())) st.shootCalm()
                        st.hold = shutter.progress
                    }
                }
                p.unbindAll()
                camera = p.bindToLifecycle(life, CameraSelector.DEFAULT_BACK_CAMERA, live, capture, look)
                st.hasTorch = camera!!.cameraInfo.hasFlashUnit()
            } catch (e: Exception) { vm.say(R.string.err_camera) }
        }, ContextCompat.getMainExecutor(c))
        val turn = object : OrientationEventListener(c) {
            override fun onOrientationChanged(d: Int) {
                if (d == ORIENTATION_UNKNOWN) return
                // A phone held flat over a page reports random turns: change only when it is clearly on its side.
                val near = when (d) { in 65..115 -> Surface.ROTATION_270; in 245..295 -> Surface.ROTATION_90; in 0..25, in 335..359 -> Surface.ROTATION_0; else -> return }
                capture.targetRotation = near
            }
        }
        turn.enable()
        onDispose { closed = true; turn.disable(); provider?.unbindAll(); worker.shutdown() }
    }
    LaunchedEffect(st.torch, camera) { camera?.cameraControl?.enableTorch(st.torch) }

    AndroidView({
        view.apply {
            setOnTouchListener { v, e ->
                if (e.action == android.view.MotionEvent.ACTION_UP) {
                    v.performClick()
                    picker.tap(Pt((e.x / v.width).coerceIn(0f, 1f), (e.y / v.height).coerceIn(0f, 1f)))
                    camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(meteringPointFactory.createPoint(e.x, e.y)).build())
                }
                true
            }
        }
    }, Modifier.fillMaxSize())
}

/** Keeps the sharper of two photos of the same page. */
private fun sharper(a: File, b: File, q: Quad?): File {
    fun sharp(f: File) = runCatching { Filters.sharpness(Pictures.decode(f, 2000).toImg(), q ?: Quad.FULL) }.getOrDefault(0f)
    // The second one must be clearly better: the first is the moment that was meant.
    return if (sharp(b) > sharp(a) * 1.04f) { a.delete(); b } else { b.delete(); a }
}

/** The live frame, upright and small. */
private fun small(f: ImageProxy): Img {
    val p = f.planes[0]; val b = p.buffer
    val step = maxOf(1, minOf(f.width, f.height) / 240)
    val w = f.width / step; val h = f.height / step
    val o = Img(w, h)
    val n = if (step > 1) 2 else 1
    for (y in 0 until h) for (x in 0 until w) {
        var r = 0; var g = 0; var bl = 0
        for (dy in 0 until n) for (dx in 0 until n) {
            val i = (y * step + dy) * p.rowStride + (x * step + dx) * p.pixelStride
            r += b.get(i).toInt() and 255; g += b.get(i + 1).toInt() and 255; bl += b.get(i + 2).toInt() and 255
        }
        val k = n * n
        o.px[y * w + x] = Img.rgb(r / k, g / k, bl / k)
    }
    return o.rotate(f.imageInfo.rotationDegrees)
}

