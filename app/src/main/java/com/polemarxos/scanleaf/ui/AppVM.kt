package com.polemarxos.scanleaf.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Book
import com.polemarxos.scanleaf.core.Detector
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.Filters
import com.polemarxos.scanleaf.core.Glare
import com.polemarxos.scanleaf.core.IdCard
import com.polemarxos.scanleaf.core.Img
import com.polemarxos.scanleaf.core.Paper
import com.polemarxos.scanleaf.core.Placed
import com.polemarxos.scanleaf.core.Quad
import com.polemarxos.scanleaf.core.Snug
import com.polemarxos.scanleaf.core.Texts
import com.polemarxos.scanleaf.core.Warp
import com.polemarxos.scanleaf.data.Doc
import com.polemarxos.scanleaf.data.Page
import com.polemarxos.scanleaf.data.PdfSize
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.Store
import com.polemarxos.scanleaf.scan.Files
import com.polemarxos.scanleaf.scan.Lang
import com.polemarxos.scanleaf.scan.Langs
import com.polemarxos.scanleaf.scan.Ocr
import com.polemarxos.scanleaf.scan.Pdfs
import com.polemarxos.scanleaf.scan.Pictures
import com.polemarxos.scanleaf.scan.toBitmap
import com.polemarxos.scanleaf.scan.toImg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

sealed interface Screen {
    data object Home : Screen
    data object Camera : Screen
    data object CardCrop : Screen
    data class Document(val doc: String) : Screen
    data class PageView(val doc: String, val page: String) : Screen
    data class Crop(val doc: String, val page: String) : Screen
    data class Sign(val doc: String, val page: String) : Screen
    data class TextView(val doc: String) : Screen
    data object Tools : Screen
    data class Tool(val kind: ToolKind) : Screen
    data object Settings : Screen
    data object Languages : Screen
}

enum class Mode { PAGE, CARD, BOOK }
enum class ToolKind { MERGE, SPLIT, PASSWORD }
enum class Format { PDF, JPG, TEXT }

data class Progress(val text: String, val part: Float? = null)
data class ToolFile(val id: String, val name: String, val file: File, val pages: Int, val password: String = "", val locked: Boolean = false)
data class CardSide(val photo: File, val quad: Quad)

/** What only the activity can do. */
interface Host {
    fun pickImages() {}
    fun pickPdf(many: Boolean) {}
    fun share(files: List<File>, mime: String) {}
    fun shareText(text: String) {}
    fun copy(text: String) {}
    fun setLock(on: Boolean) {}
    fun unlock() {}
    fun language(): String = ""
    fun setLanguage(tag: String) {}
    fun checkUpdates() {}
    fun saveBackup() {}
    fun openBackup() {}
    fun openSettings() {}
    object None : Host
}

class AppVM(app: Application) : AndroidViewModel(app) {
    val store = Store(app.filesDir)
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val top get() = stack.last()
    var progress by mutableStateOf<Progress?>(null)
    var locked by mutableStateOf(false)
    val messages = Channel<String>(Channel.BUFFERED)

    /** Set by the activity, so texts follow the language chosen in the app. */
    var text: (Int, Array<out Any>) -> String = { id, a -> app.getString(id, *a) }
    fun s(id: Int, vararg a: Any) = text(id, a)
    fun say(id: Int, vararg a: Any) { messages.trySend(s(id, *a)) }

    fun open(s: Screen) { if (top != s) stack.add(s) }
    fun back(): Boolean { if (stack.size < 2) return false; stack.removeAt(stack.lastIndex); return true }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }

    /** Pages whose picture is being made or whose text is being read. */
    val working = mutableStateListOf<String>()
    val reading = mutableStateListOf<String>()
    private val drawing = Mutex()

    init {
        if (!app.packageName.endsWith(".test")) viewModelScope.launch(Dispatchers.IO) {
            for (d in listOf("share", "tools", "update")) File(app.cacheDir, d).deleteRecursively()
            File(app.cacheDir, "shot").listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3600_000) it.delete() }
        }
        // Photos taken just before the app was closed.
        for (d in store.docs.value) for (p in d.pages) if (p.rev == 0) process(d.id, p.id, emptyList(), Mode.PAGE)
    }

    private fun fail(e: Throwable) {
        if (e is CancellationException) throw e
        when (e) {
            is OutOfMemoryError -> say(R.string.err_memory)
            is Pdfs.NeedsPassword -> say(R.string.err_password)
            else -> say(R.string.err_generic, e.message ?: e.javaClass.simpleName)
        }
    }

    /** Runs long work with a window that shows it. */
    private fun work(title: Int, block: suspend () -> Unit): Job = viewModelScope.launch {
        progress = Progress(s(title))
        try { block() } catch (e: Throwable) { fail(e) } finally { progress = null }
    }

    // ---------- new pages ----------

    /** The document the camera adds to; null = a new one with the first photo. */
    var cameraDoc by mutableStateOf<String?>(null)
    var mode by mutableStateOf(Mode.PAGE)
    var taken by mutableStateOf(0)
    val card = mutableStateListOf<CardSide>()

    fun startCamera(doc: String?) { firstShot = null; glareFor = null; cameraDoc = doc; taken = 0; card.clear(); mode = Mode.PAGE; open(Screen.Camera) }

    private fun newDoc(folder: String = currentFolder ?: ""): Doc {
        val now = System.currentTimeMillis()
        val date = java.text.SimpleDateFormat("d MMM yyyy HH.mm", java.util.Locale.forLanguageTag(s(R.string.lang_tag))).format(java.util.Date(now))
        return store.put(Doc(Store.newId(), s(R.string.new_title, date), folder, now))
    }

    /** The first of two photos against reflections, waiting for the second. */
    var firstShot by mutableStateOf<Shot?>(null)
    /** A finished page that gets a second photo. */
    var glareFor by mutableStateOf<Pair<String, String>?>(null)
    class Shot(val photo: File, val live: List<Quad>, val chosen: Boolean)
    val twoShots get() = glareFor == null && Prefs.value.glare && mode != Mode.CARD

    /** Another photo of this page, from a slightly different angle, takes the reflections out. */
    fun startGlare(doc: String, id: String) { startCamera(doc); mode = Mode.PAGE; glareFor = doc to id }

    fun undoGlare(doc: String, id: String) {
        val b = store.before(doc, id); if (!b.exists()) return
        redraw(doc, id) { b.copyTo(store.photo(doc, id), true); b.delete() }
    }

    /** The page is drawn again from its changed photo. */
    private fun redraw(doc: String, id: String, first: () -> Unit) {
        working += id
        viewModelScope.launch {
            try {
                drawing.withLock { withContext(Dispatchers.Default) {
                    val p = store.get(doc)?.page(id) ?: return@withContext
                    first()
                    val done = Pictures.render(store, doc, p); val old = store.result(doc, p)
                    store.editPage(doc, id) { it.copy(w = done.w, h = done.h, rev = done.rev, text = null, words = emptyList()) }
                    old.delete()
                } }
                autoRead(doc)
            } catch (e: NoMatch) { say(R.string.glare_failed) } catch (e: Throwable) { fail(e) } finally { working -= id }
        }
    }
    private class NoMatch : Exception()

    private fun secondPhoto(doc: String, id: String, f: File) = redraw(doc, id) {
        try {
            val p = store.get(doc)!!.page(id)!!; val photo = store.photo(doc, id)
            val a = Pictures.decode(photo, Pictures.PHOTO_SIDE).toImg(); val b = Pictures.decode(f, Pictures.PHOTO_SIDE).toImg()
            // The new photo may show this page alone or the whole open book.
            val found = ArrayList<Quad>(); Detector.exact(b)?.let { found += it.quad }
            val book = Detector.exact(b, true)?.quad ?: Quad.FULL
            found += book; Book.split(b, book).let { found += it.first; found += it.second }
            val q = Glare.match(a, p.quad, b, found) ?: throw NoMatch()
            if (Glare.merge(a, p.quad, b, q) < 0) throw NoMatch()
            store.before(doc, id).let { if (!it.exists()) photo.copyTo(it) }
            Pictures.saveJpeg(a.toBitmap(), photo, 93)
        } finally { f.delete() }
    }

    /** [chosen]: [live] holds the one shape the user tapped. */
    fun photoTaken(f: File, live: List<Quad> = emptyList(), chosen: Boolean = false) {
        glareFor?.let { (doc, id) -> glareFor = null; if (top == Screen.Camera) stack.removeAt(stack.lastIndex); secondPhoto(doc, id, f); return }
        if (twoShots && firstShot == null) { firstShot = Shot(f, live, chosen); return }
        firstShot?.let { one -> firstShot = null; take(one.photo, one.live, one.chosen, f); return }
        take(f, live, chosen, null)
    }

    /** Goes on with the first photo alone. */
    fun skipSecond() { firstShot?.let { one -> firstShot = null; take(one.photo, one.live, one.chosen, null) } }

    private fun take(f: File, live: List<Quad>, chosen: Boolean, second: File?) {
        if (mode == Mode.CARD) {
            viewModelScope.launch {
                val q = withContext(Dispatchers.Default) { runCatching { val img = Pictures.decode(f, 1600).toImg(); if (chosen && live.isNotEmpty()) Detector.chosen(img, live[0]) else Detector.exact(img)?.quad }.getOrNull() }
                card += CardSide(f, q ?: live.firstOrNull() ?: Quad(com.polemarxos.scanleaf.core.Pt(.1f, .3f), com.polemarxos.scanleaf.core.Pt(.9f, .3f), com.polemarxos.scanleaf.core.Pt(.9f, .7f), com.polemarxos.scanleaf.core.Pt(.1f, .7f)))
                if (card.size == 2) openCardCrop()
            }
            return
        }
        val doc = cameraDoc?.takeIf { store.get(it) != null } ?: newDoc().id.also { cameraDoc = it }
        val id = add(doc) { f.copyTo(it, true); f.delete() } ?: return
        taken++
        process(doc, id, live, mode, chosen, second)
    }

    fun openCardCrop() { if (card.isNotEmpty() && top == Screen.Camera) { stack.removeAt(stack.lastIndex); stack.add(Screen.CardCrop) } }

    fun finishCamera() {
        glareFor = null; skipSecond()
        val doc = cameraDoc
        if (top == Screen.Camera) stack.removeAt(stack.lastIndex)
        if (taken > 0 && doc != null && (top as? Screen.Document)?.doc != doc) open(Screen.Document(doc))
    }

    private fun add(doc: String, write: (File) -> Unit): String? {
        val p = Page(Store.newId(), filter = Prefs.value.filter, flat = Prefs.value.flat)
        return try {
            store.docDir(doc).mkdirs()
            write(store.photo(doc, p.id))
            store.edit(doc) { it.copy(pages = it.pages + p) }
            p.id
        } catch (e: Exception) { fail(e); null }
    }

    private fun process(doc: String, id: String, live: List<Quad>, mode: Mode, chosen: Boolean = false, second: File? = null) {
        working += id
        viewModelScope.launch {
            try {
                drawing.withLock {
                    withContext(Dispatchers.Default) {
                        val f = store.photo(doc, id)
                        val b = Pictures.decode(f, Pictures.PHOTO_SIDE)
                        Pictures.saveJpeg(b, f, 90)
                        val img = b.toImg()
                        var found = if (chosen && live.isNotEmpty()) listOf(Detector.chosen(img, live[0])) else if (mode == Mode.PAGE && Prefs.value.sheets) Detector.severalExact(img).map { it.quad } else listOfNotNull(Detector.exact(img, mode == Mode.BOOK)?.quad)
                        // The photo shows another shape than the calm live outline that the user saw: that one is taken, when it is in the photo.
                        val seen = live.singleOrNull()
                        if (!chosen && seen != null && found.size < 2 && found.firstOrNull()?.let { it.distance(seen) > 0.09f } == true) Detector.follow(img.shrinkTo(1100), seen)?.let { found = listOf(Detector.chosen(img, it)) }
                        // What the live picture showed counts when the photo itself shows less.
                        val quads = if (found.isEmpty() || (!chosen && mode == Mode.PAGE && live.size > found.size)) live.ifEmpty { listOf(Quad.FULL) } else found
                        if (second != null) {
                            val other = Pictures.decode(second, Pictures.PHOTO_SIDE).toImg()
                            val there = if (mode == Mode.BOOK) listOfNotNull(Detector.exact(other, true)?.quad) else Detector.severalExact(other).map { it.quad }
                            val parts = quads.map { q -> Glare.match(img, q, other, there)?.let { Glare.merge(img, q, other, it) } ?: -1f }
                            if (parts.any { it > 0 }) { f.copyTo(store.before(doc, id), true); Pictures.saveJpeg(img.toBitmap(), f, 93) }
                            if (parts.any { it < 0 }) say(R.string.glare_failed)
                        }
                        val p = store.get(doc)?.page(id) ?: return@withContext
                        val n = if (mode == Mode.BOOK) Book.split(img, quads[0]).let { divide(doc, p.copy(rotation = it.turn), listOf(Snug.page(img, it.first, it.bound[0]), Snug.page(img, it.second, it.bound[1])), it.bound) } else divide(doc, p, quads.map { Snug.page(img, it, -1) })
                        if (n > 1 && cameraDoc == doc && taken > 0) withContext(Dispatchers.Main) { taken += n - 1 }
                    }
                }
                autoRead(doc)
            } catch (e: Throwable) {
                // A photo that cannot be opened must not stay as an empty page.
                if (store.get(doc)?.page(id)?.rev == 0) store.deletePages(doc, setOf(id))
                fail(e)
            } finally { second?.delete(); working -= id }
        }
    }

    /** Puts one page for each part of the photo in the place of [p]. Every page keeps the whole photo, so its edges can still be moved. */
    private fun divide(doc: String, p: Page, parts: List<Quad>, bound: List<Int>? = null): Int {
        val pages = parts.mapIndexed { i, q ->
            val page = if (i == 0) p.copy(quad = q, bound = bound?.get(i) ?: -1) else p.copy(id = Store.newId(), quad = q, bound = bound?.get(i) ?: -1, rev = 0, signs = emptyList()).also { store.photo(doc, p.id).copyTo(store.photo(doc, it.id), true); store.before(doc, p.id).let { b -> if (b.exists()) b.copyTo(store.before(doc, it.id), true) } }
            Pictures.render(store, doc, page)
        }
        store.edit(doc) { d -> d.copy(pages = d.pages.flatMap { if (it.id == p.id) pages else listOf(it) }) }
        return pages.size
    }

    /** For two sheets that touch each other, where no table shows between them. */
    fun splitPage(doc: String, id: String) {
        working += id
        viewModelScope.launch {
            try {
                drawing.withLock {
                    withContext(Dispatchers.Default) {
                        val p = store.get(doc)?.page(id) ?: return@withContext
                        val old = store.result(doc, p)
                        val (a, b) = Book.halves(Pictures.decode(store.photo(doc, id), 1600).toImg(), p.quad)
                        divide(doc, p.copy(text = null, words = emptyList(), signs = emptyList()), listOf(a, b))
                        old.delete()
                    }
                }
                autoRead(doc)
            } catch (e: Throwable) { fail(e) } finally { working -= id }
        }
    }

    fun importImages(uris: List<Uri>, into: String? = importInto) {
        if (uris.isEmpty()) return
        importInto = null
        work(R.string.opening) {
            val doc = into?.takeIf { store.get(it) != null } ?: newDoc().id
            val ids = withContext(Dispatchers.IO) { uris.mapNotNull { u -> add(doc) { f -> Pdfs.fetch(getApplication(), u, f) } } }
            if (ids.isEmpty()) { store.get(doc)?.takeIf { it.pages.isEmpty() }?.let { store.delete(it.id) }; return@work }
            ids.forEach { process(doc, it, emptyList(), Mode.PAGE) }
            if (top == Screen.Camera) { cameraDoc = doc; taken += ids.size; finishCamera() } else if ((top as? Screen.Document)?.doc != doc) open(Screen.Document(doc))
        }
    }

    /** Set before the picture chooser opens from inside a document. */
    var importInto: String? = null

    fun importPdf(u: Uri) { startTool(ToolKind.SPLIT, asDocument = true); addToolFiles(listOf(u)) }

    /** Makes the pages of a PDF into a document that can be edited like a scan. */
    fun pdfToDocument(t: ToolFile) = work(R.string.opening) {
        val doc = newDoc()
        try {
            withContext(Dispatchers.Default) {
                store.edit(doc.id) { it.copy(title = t.name.removeSuffix(".pdf").removeSuffix(".PDF")) }
                Pdfs.pictures(t.file, t.password, File(t.file.path + ".open")) { i, n, b ->
                    progress = Progress(s(R.string.page_of, i + 1, n), i / n.toFloat())
                    val p = Page(Store.newId())
                    Pictures.saveJpeg(b, store.photo(doc.id, p.id))
                    val done = Pictures.render(store, doc.id, p)
                    store.edit(doc.id) { it.copy(pages = it.pages + done) }
                }
            }
            home(); open(Screen.Document(doc.id)); autoRead(doc.id)
        } catch (e: Throwable) { store.delete(doc.id); throw e }
    }

    fun finishCard(sides: List<CardSide>) = work(R.string.making_page) {
        val into = cameraDoc?.takeIf { store.get(it) != null }
        val doc = into ?: newDoc().id
        try {
            withContext(Dispatchers.Default) {
                val cut = sides.map { s ->
                    val photo = Pictures.decode(s.photo, Pictures.PHOTO_SIDE).toImg()
                    val q = s.quad.scale(photo.w.toFloat(), photo.h.toFloat())
                    Filters.apply(Warp.page(photo, s.quad, 1400, IdCard.aspect(Warp.aspect(q, photo.w, photo.h))), Filter.NO_SHADOWS)
                }
                val p = Page(Store.newId())
                store.docDir(doc).mkdirs()
                Pictures.saveJpeg(IdCard.sheet(cut).toBitmap(), store.photo(doc, p.id), 94)
                val done = Pictures.render(store, doc, p)
                store.edit(doc) { it.copy(pages = it.pages + done) }
            }
        } catch (e: Throwable) { if (into == null) store.delete(doc); throw e }
        sides.forEach { it.photo.delete() }
        card.clear()
        if (top == Screen.CardCrop) stack.removeAt(stack.lastIndex)
        if ((top as? Screen.Document)?.doc != doc) open(Screen.Document(doc))
        autoRead(doc)
    }

    // ---------- changing pages ----------

    /** Draws the page with the change first and shows it only when it is ready. */
    fun change(doc: String, ids: List<String>, f: (Page) -> Page) {
        working += ids
        viewModelScope.launch {
            for (id in ids) {
                try {
                    drawing.withLock {
                        withContext(Dispatchers.Default) {
                            val p = store.get(doc)?.page(id) ?: return@withContext
                            val want = f(p)
                            if (want == p) return@withContext
                            val moved = want.quad != p.quad || want.rotation != p.rotation || want.flat != p.flat
                            val done = Pictures.render(store, doc, want)
                            val old = store.result(doc, p)
                            store.editPage(doc, id) {
                                it.copy(quad = done.quad, rotation = done.rotation, flat = done.flat, filter = done.filter, w = done.w, h = done.h, rev = done.rev, signs = done.signs,
                                    text = if (moved) null else it.text, words = if (moved) emptyList() else it.words)
                            }
                            old.delete()
                        }
                    }
                } catch (e: Throwable) { fail(e) } finally { working -= id }
            }
            autoRead(doc)
        }
    }

    fun rotate(doc: String, id: String) = change(doc, listOf(id)) { p ->
        // Signatures turn with the page.
        p.copy(rotation = (p.rotation + 90) % 360, signs = p.signs.map { it.copy(x = 1 - it.y, y = it.x, width = it.width * p.aspect, angle = it.angle + 90) })
    }

    suspend fun photo(doc: String, id: String): Bitmap? = withContext(Dispatchers.Default) { runCatching { Pictures.decode(store.photo(doc, id), 1600) }.getOrNull() }
    suspend fun previews(doc: String, p: Page) = withContext(Dispatchers.Default) { runCatching { Pictures.previews(store, doc, p) }.getOrDefault(emptyList()) }
    suspend fun findPage(b: Bitmap): Quad? = withContext(Dispatchers.Default) { Detector.exact(b.toImg())?.quad }
    fun sign(doc: String, id: String, signs: List<Placed>) { store.editPage(doc, id) { it.copy(signs = signs) } }

    fun deletePages(doc: String, ids: Set<String>) {
        store.deletePages(doc, ids)
        if (store.get(doc) == null) stack.removeAll { it.docId() == doc }
    }

    fun extract(doc: String, ids: Set<String>) {
        val d = store.get(doc) ?: return
        val n = store.extract(doc, ids, s(R.string.title_part, d.title)) ?: return
        stack.removeAll { it.docId() == doc }; open(Screen.Document(n.id)); say(R.string.moved_new)
    }

    fun deleteDocs(ids: Set<String>) { ids.forEach { store.delete(it) }; stack.removeAll { it.docId() in ids } }
    fun merge(ids: List<String>) = work(R.string.merging) {
        val d = withContext(Dispatchers.IO) { store.merge(ids) } ?: return@work
        open(Screen.Document(d.id))
    }

    var currentFolder by mutableStateOf<String?>(null)

    // ---------- text ----------

    private var reader: Job? = null
    private val queue = ArrayDeque<Pair<String, String>>()

    private fun autoRead(doc: String) { if (Prefs.value.autoText && Langs.installed.value.isNotEmpty()) read(doc) }

    /** Reads the pages of a document that have no text yet, one after the other. */
    fun read(doc: String, again: Boolean = false) {
        if (Langs.installed.value.isEmpty()) return
        val d = store.get(doc) ?: return
        for (p in d.pages) if (p.rev > 0 && (again || p.text == null) && (doc to p.id) !in queue && p.id !in reading) { queue += doc to p.id; reading += p.id }
        if (reader?.isActive == true) return
        reader = viewModelScope.launch {
            while (true) {
                val (did, pid) = queue.removeFirstOrNull() ?: break
                try {
                    withContext(Dispatchers.Default) {
                        val now = store.get(did) ?: return@withContext
                        val p = now.page(pid) ?: return@withContext
                        val r = Ocr.read(Pictures.decode(store.result(did, p), Pictures.PAGE_SIDE))
                        // The page may have been turned or cut again while it was being read.
                        store.editPage(did, pid, touch = false) { if (it.quad == p.quad && it.rotation == p.rotation) it.copy(text = r.text, words = r.words) else it }
                    }
                } catch (e: Throwable) { fail(e) } finally { reading -= pid }
            }
        }
    }

    val loading = androidx.compose.runtime.mutableStateMapOf<String, Float>()

    fun getLanguages(codes: List<String>, thenRead: String? = null) {
        viewModelScope.launch {
            for (code in codes) {
                val l = Langs.all.first { it.code == code }
                if (code in loading || code in Langs.installed.value) continue
                loading[code] = 0f
                try { Langs.download(l) { loading[code] = it } } catch (e: Throwable) { if (e is CancellationException) throw e; say(R.string.err_download, l.name(java.util.Locale.forLanguageTag(s(R.string.lang_tag)))) }
                loading.remove(code)
            }
            thenRead?.let { read(it) }
        }
    }

    // ---------- sending and saving ----------

    fun export(doc: Doc, format: Format, paper: Paper, size: PdfSize, password: String, share: Boolean, host: Host) = work(R.string.making_file) {
        if (doc.pages.any { it.rev == 0 }) { say(R.string.still_working); return@work }
        val dir = File(getApplication<Application>().cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        val base = Texts.fileName(doc.title)
        val (files, mime) = withContext(Dispatchers.Default) {
            when (format) {
                Format.PDF -> {
                    val f = File(dir, "$base.pdf")
                    Pdfs.write(getApplication(), store, doc, f, paper, size, password) { i -> if (doc.pages.size > 1) progress = Progress(s(R.string.page_of, i + 1, doc.pages.size), i / doc.pages.size.toFloat()) }
                    listOf(f) to "application/pdf"
                }
                Format.JPG -> doc.pages.mapIndexed { i, p ->
                    val f = File(dir, if (doc.pages.size == 1) "$base.jpg" else "$base ${"%02d".format(java.util.Locale.US, i + 1)}.jpg")
                    val side = when (size) { PdfSize.FULL -> Pictures.PAGE_SIDE; PdfSize.MEDIUM -> 1950; PdfSize.SMALL -> 1400 }
                    Pictures.saveJpeg(Pictures.finished(store, doc, p, side), f, if (size == PdfSize.SMALL) 65 else 88); f
                } to "image/jpeg"
                Format.TEXT -> listOf(File(dir, "$base.txt").apply { writeText(doc.text) }) to "text/plain"
            }
        }
        if (share) host.share(files, mime) else {
            val names = withContext(Dispatchers.IO) { files.map { Files.save(getApplication(), it, it.name, mime) } }
            dir.deleteRecursively()
            if (names.size == 1) say(R.string.saved_as, names[0]) else say(R.string.saved_many, names.size)
        }
    }

    /** Several documents: one PDF each. */
    fun shareDocs(ids: Set<String>, host: Host) = work(R.string.making_file) {
        val dir = File(getApplication<Application>().cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        val p = Prefs.value
        val files = withContext(Dispatchers.Default) {
            store.docs.value.filter { it.id in ids && it.pages.isNotEmpty() && it.pages.all { x -> x.rev > 0 } }.map { d ->
                val base = Texts.fileName(d.title)
                var f = File(dir, "$base.pdf"); var n = 2
                while (f.exists()) f = File(dir, "$base (${n++}).pdf")
                f.also { Pdfs.write(getApplication(), store, d, it, p.paper, p.size) }
            }
        }
        if (files.isEmpty()) say(R.string.still_working) else host.share(files, "application/pdf")
    }

    // ---------- PDF tools ----------

    val toolFiles = mutableStateListOf<ToolFile>()
    var toolAsDocument by mutableStateOf(false)

    fun startTool(k: ToolKind, asDocument: Boolean = false) { toolFiles.clear(); toolAsDocument = asDocument; open(Screen.Tool(k)) }

    fun addToolFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val many = (top as? Screen.Tool)?.kind == ToolKind.MERGE
        if (!many) toolFiles.clear()
        work(R.string.opening) {
            for (u in if (many) uris else uris.take(1)) {
                val id = Store.newId()
                val t = withContext(Dispatchers.IO) {
                    val f = Pdfs.fetch(getApplication(), u, File(getApplication<Application>().cacheDir, "tools/$id.pdf"))
                    val name = Files.name(getApplication(), u) ?: "PDF"
                    try { ToolFile(id, name, f, Pdfs.count(f)) }
                    catch (e: Pdfs.NeedsPassword) { ToolFile(id, name, f, 0, locked = true) }
                    catch (e: Exception) { f.delete(); null }
                }
                if (t == null) say(R.string.err_not_pdf) else toolFiles += t
            }
        }
    }

    fun unlockTool(t: ToolFile, password: String) = work(R.string.opening) {
        val n = withContext(Dispatchers.IO) { Pdfs.count(t.file, password) }
        val i = toolFiles.indexOfFirst { it.id == t.id }
        if (i >= 0) toolFiles[i] = t.copy(pages = n, password = password, locked = false)
    }

    fun runMerge(name: String, share: Boolean, host: Host) = tool(share, host) { dir ->
        listOf(File(dir, Texts.fileName(name) + ".pdf").also { Pdfs.merge(toolFiles.map { t -> t.file to t.password }, it) })
    }

    fun runSplit(t: ToolFile, groups: List<IntRange>, share: Boolean, host: Host) = tool(share, host) { dir ->
        val base = Texts.fileName(t.name.removeSuffix(".pdf"))
        Pdfs.split(t.file, t.password, groups) { g ->
            val part = if (g.first == g.last) "${g.first}" else "${g.first}-${g.last}"
            var f = File(dir, "$base ($part).pdf"); var n = 2
            while (f.exists()) f = File(dir, "$base ($part) ${n++}.pdf")
            f
        }
    }

    fun runPassword(t: ToolFile, password: String, share: Boolean, host: Host) = tool(share, host) { dir ->
        listOf(File(dir, Texts.fileName(t.name.removeSuffix(".pdf")) + ".pdf").also { Pdfs.setPassword(t.file, t.password, password, it) })
    }

    private fun tool(share: Boolean, host: Host, make: (File) -> List<File>) = work(R.string.making_file) {
        val dir = File(getApplication<Application>().cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        val files = withContext(Dispatchers.Default) { make(dir) }
        if (share) host.share(files, "application/pdf") else {
            val names = withContext(Dispatchers.IO) { files.map { Files.save(getApplication(), it, it.name, "application/pdf") } }
            if (names.size == 1) say(R.string.saved_as, names[0]) else say(R.string.saved_many, names.size)
        }
    }

    // ---------- backup ----------

    fun backup(u: Uri) = work(R.string.b_saving) {
        withContext(Dispatchers.IO) { store.backup(getApplication<Application>().contentResolver.openOutputStream(u, "wt")!!) }
        say(R.string.b_saved)
    }

    fun restore(u: Uri) = work(R.string.b_opening) {
        val n = withContext(Dispatchers.IO) { store.restore(getApplication<Application>().contentResolver.openInputStream(u)!!, File(getApplication<Application>().cacheDir, "restore")) }
        if (n < 0) say(R.string.b_wrong) else say(R.string.b_restored, n)
    }

    fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(getApplication(), bytes)
}

fun Screen.docId(): String? = when (this) {
    is Screen.Document -> doc
    is Screen.PageView -> doc
    is Screen.Crop -> doc
    is Screen.Sign -> doc
    is Screen.TextView -> doc
    else -> null
}
