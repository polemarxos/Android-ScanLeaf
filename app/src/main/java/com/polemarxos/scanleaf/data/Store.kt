package com.polemarxos.scanleaf.data

import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.Placed
import com.polemarxos.scanleaf.core.Pt
import com.polemarxos.scanleaf.core.Quad
import com.polemarxos.scanleaf.core.Signature
import com.polemarxos.scanleaf.core.Word
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class Page(
    val id: String,
    val quad: Quad = Quad.FULL,
    val rotation: Int = 0,
    val filter: Filter = Filter.ORIGINAL,
    /** Size of the finished picture; [rev] grows with every change, so old pictures are never shown. */
    val w: Int = 0,
    val h: Int = 0,
    val rev: Int = 0,
    /** Null until the text has been read. */
    val text: String? = null,
    val words: List<Word> = emptyList(),
    val signs: List<Placed> = emptyList(),
    /** Curved lines are made straight. */
    val flat: Boolean = false,
    /** The side of the photo's page that is bound into a book: 0 top, 1 right, 2 bottom, 3 left; -1 = none. */
    val bound: Int = -1,
) {
    val aspect get() = if (w > 0 && h > 0) w.toFloat() / h else 0.707f
}

data class Doc(
    val id: String,
    val title: String,
    val folder: String = "",
    val created: Long = 0,
    val modified: Long = 0,
    val pages: List<Page> = emptyList(),
) {
    fun page(id: String) = pages.firstOrNull { it.id == id }
    val text get() = pages.mapNotNull { it.text?.trim()?.ifEmpty { null } }.joinToString("\n\n")
}

/** All documents, in the app's own storage: docs/<id>/doc.json plus the photos. */
class Store(private val root: File) {
    private val dir = File(root, "docs")
    private val state = MutableStateFlow<List<Doc>>(emptyList())
    val docs: StateFlow<List<Doc>> get() = state
    private val folderState = MutableStateFlow<List<String>>(emptyList())
    val folders: StateFlow<List<String>> get() = folderState
    private val signState = MutableStateFlow<List<Signature>>(emptyList())
    val signs: StateFlow<List<Signature>> get() = signState

    init { load() }

    @Synchronized fun load() {
        dir.mkdirs()
        state.value = dir.listFiles().orEmpty().mapNotNull { d -> runCatching { readDoc(JSONObject(File(d, "doc.json").readText())) }.getOrNull() }
            .sortedByDescending { it.modified }
        val own = runCatching { JSONObject(File(root, "library.json").readText()) }.getOrNull() ?: JSONObject()
        val names = own.optJSONArray("folders").strings() + state.value.map { it.folder }.filter { it.isNotEmpty() }
        folderState.value = names.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
        signState.value = own.optJSONArray("signs")?.let { a -> List(a.length()) { readSign(a.getJSONObject(it)) } }.orEmpty()
    }

    fun get(id: String) = state.value.firstOrNull { it.id == id }
    fun docDir(id: String) = File(dir, id)
    fun photo(doc: String, page: String) = File(docDir(doc), "$page.jpg")
    /** The photo as it was before reflections were taken out. */
    fun before(doc: String, page: String) = File(docDir(doc), "$page-before.jpg")
    /** The finished picture. PNG for black and white, JPEG for the rest. */
    fun result(doc: String, p: Page) = File(docDir(doc), "${p.id}-${p.rev}.${if (p.filter == Filter.BW) "png" else "jpg"}")

    @Synchronized fun put(doc: Doc, touch: Boolean = true): Doc {
        val d = if (touch) doc.copy(modified = System.currentTimeMillis()) else doc
        docDir(d.id).mkdirs()
        write(File(docDir(d.id), "doc.json"), json(d).toString())
        state.value = (state.value.filter { it.id != d.id } + d).sortedByDescending { it.modified }
        return d
    }

    /** Changes a document as it is now; pages being read or drawn in the background never undo each other. */
    @Synchronized fun edit(id: String, touch: Boolean = true, f: (Doc) -> Doc): Doc? {
        val now = get(id) ?: return null
        val next = f(now)
        return if (next == now) now else put(next, touch)
    }

    fun editPage(doc: String, page: String, touch: Boolean = true, f: (Page) -> Page) =
        edit(doc, touch) { d -> d.copy(pages = d.pages.map { if (it.id == page) f(it) else it }) }

    @Synchronized fun delete(id: String) {
        docDir(id).deleteRecursively()
        state.value = state.value.filter { it.id != id }
    }

    @Synchronized fun deletePages(id: String, pages: Set<String>) {
        val d = get(id) ?: return
        if (d.pages.all { it.id in pages }) { delete(id); return }
        put(d.copy(pages = d.pages.filter { it.id !in pages }))
        docDir(id).listFiles()?.forEach { f -> if (pages.any { f.name.startsWith(it) }) f.delete() }
    }

    /** Puts the pages of [ids] after each other in the first document. */
    @Synchronized fun merge(ids: List<String>): Doc? {
        val first = get(ids.firstOrNull() ?: return null) ?: return null
        val pages = first.pages.toMutableList()
        for (id in ids.drop(1)) { val d = get(id) ?: continue; pages += movePages(d, d.pages, first.id) }
        val out = put(first.copy(pages = pages))
        ids.drop(1).forEach { delete(it) }
        return out
    }

    /** Moves pages out into a new document. */
    @Synchronized fun extract(id: String, ids: Set<String>, title: String): Doc? {
        val d = get(id) ?: return null
        val out = d.pages.filter { it.id in ids }
        if (out.isEmpty() || out.size == d.pages.size) return null
        val n = Doc(newId(), title, d.folder, System.currentTimeMillis())
        docDir(n.id).mkdirs()
        val moved = movePages(d, out, n.id)
        val made = put(n.copy(pages = moved))
        deletePages(id, ids)
        return made
    }

    private fun movePages(from: Doc, pages: List<Page>, to: String): List<Page> = pages.map { p ->
        val fresh = p.copy(id = newId())
        photo(from.id, p.id).takeIf { it.exists() }?.copyTo(photo(to, fresh.id), true)
        result(from.id, p).takeIf { it.exists() }?.copyTo(result(to, fresh), true)
        fresh
    }

    // ---------- folders and signatures ----------

    @Synchronized fun addFolder(name: String) {
        val n = name.trim()
        if (n.isEmpty() || folderState.value.any { it.equals(n, true) }) return
        folderState.value = (folderState.value + n).sortedWith(String.CASE_INSENSITIVE_ORDER); saveOwn()
    }

    @Synchronized fun renameFolder(old: String, name: String) {
        val n = name.trim()
        if (n.isEmpty() || n == old) return
        val target = folderState.value.firstOrNull { it != old && it.equals(n, true) } ?: n
        state.value.filter { it.folder == old }.forEach { put(it.copy(folder = target), touch = false) }
        folderState.value = (folderState.value - old + target).distinct().sortedWith(String.CASE_INSENSITIVE_ORDER); saveOwn()
    }

    /** The documents stay, without a folder. */
    @Synchronized fun deleteFolder(name: String) {
        state.value.filter { it.folder == name }.forEach { put(it.copy(folder = ""), touch = false) }
        folderState.value -= name; saveOwn()
    }

    @Synchronized fun addSign(s: Signature) { signState.value = listOf(s) + signState.value; saveOwn() }
    @Synchronized fun deleteSign(id: String) { signState.value = signState.value.filter { it.id != id }; saveOwn() }

    private fun saveOwn() = write(File(root, "library.json"),
        JSONObject().put("folders", JSONArray(folderState.value)).put("signs", JSONArray(signState.value.map { json(it) })).toString())

    // ---------- backup ----------

    fun backup(out: OutputStream) = ZipOutputStream(out.buffered()).use { z ->
        z.setLevel(1)
        val files = listOf(File(root, "library.json")) + dir.walkTopDown().filter { it.isFile }
        for (f in files) if (f.exists()) {
            z.putNextEntry(ZipEntry(f.relativeTo(root).invariantSeparatorsPath)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
        }
    }

    /** Adds the documents of a backup; those already here stay as they are. Returns how many were added, -1 if it is not a backup. */
    fun restore(input: InputStream, temp: File): Int {
        temp.deleteRecursively(); temp.mkdirs()
        try {
            ZipInputStream(input.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    // Only the names a backup has: nothing may be written outside the folder.
                    if (!Regex("library\\.json|docs/[A-Za-z0-9]+/[A-Za-z0-9.-]+").matches(e.name) || ".." in e.name) continue
                    val f = File(temp, e.name); f.parentFile!!.mkdirs(); f.outputStream().use { z.copyTo(it) }
                }
            }
            val other = Store(temp)
            if (other.docs.value.isEmpty() && !File(temp, "library.json").exists()) return -1
            var n = 0
            for (d in other.docs.value) if (get(d.id) == null) {
                other.docDir(d.id).copyRecursively(docDir(d.id), true); n++
            }
            synchronized(this) {
                folderState.value = (folderState.value + other.folders.value).distinct()
                signState.value = signState.value + other.signs.value.filter { s -> signState.value.none { it.id == s.id } }
                saveOwn(); load()
            }
            return n
        } finally { temp.deleteRecursively() }
    }

    companion object {
        fun newId() = UUID.randomUUID().toString().replace("-", "").take(16)

        private fun write(f: File, text: String) {
            val t = File(f.path + ".tmp"); t.writeText(text)
            if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
        }

        private fun JSONArray?.strings() = this?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        private fun floats(v: List<Float>) = JSONArray().also { a -> v.forEach { a.put(Math.round(it * 100000) / 100000.0) } }
        private fun JSONArray.f(i: Int) = getDouble(i).toFloat()

        private fun json(s: Signature) = JSONObject().put("id", s.id).put("aspect", s.aspect.toDouble())
            .put("lines", JSONArray().also { a -> s.lines.forEach { l -> a.put(floats(l.flatMap { listOf(it.x, it.y) })) } })

        private fun readSign(o: JSONObject): Signature {
            val ls = o.getJSONArray("lines")
            return Signature(o.getString("id"), List(ls.length()) { i -> val l = ls.getJSONArray(i); List(l.length() / 2) { Pt(l.f(it * 2), l.f(it * 2 + 1)) } }, o.getDouble("aspect").toFloat())
        }

        private fun json(d: Doc) = JSONObject().put("id", d.id).put("title", d.title).put("folder", d.folder).put("created", d.created).put("modified", d.modified)
            .put("pages", JSONArray().also { a ->
                for (p in d.pages) a.put(JSONObject().put("id", p.id).put("quad", floats(p.quad.points.flatMap { listOf(it.x, it.y) }))
                    .put("rotation", p.rotation).put("filter", p.filter.name).put("w", p.w).put("h", p.h).put("rev", p.rev).put("flat", p.flat).put("bound", p.bound).putOpt("text", p.text)
                    .put("words", JSONArray().also { w -> p.words.forEach { x -> w.put(x.text); w.put(floats(listOf(x.l, x.t, x.r, x.b))) } })
                    .put("signs", JSONArray().also { s ->
                        p.signs.forEach { x -> s.put(JSONObject().put("sign", json(x.sign)).put("at", floats(listOf(x.x, x.y, x.width, x.angle))).put("color", x.color)) }
                    }))
            })

        private fun readDoc(o: JSONObject): Doc {
            val ps = o.getJSONArray("pages")
            return Doc(o.getString("id"), o.getString("title"), o.optString("folder"), o.optLong("created"), o.optLong("modified"), List(ps.length()) { i ->
                val p = ps.getJSONObject(i)
                val q = p.getJSONArray("quad"); val w = p.optJSONArray("words") ?: JSONArray(); val s = p.optJSONArray("signs") ?: JSONArray()
                Page(p.getString("id"), Quad.of(List(4) { Pt(q.f(it * 2), q.f(it * 2 + 1)) }), p.optInt("rotation"),
                    runCatching { Filter.valueOf(p.getString("filter")) }.getOrDefault(Filter.ORIGINAL), p.optInt("w"), p.optInt("h"), p.optInt("rev"),
                    if (p.has("text")) p.getString("text") else null,
                    List(w.length() / 2) { k -> val b = w.getJSONArray(k * 2 + 1); Word(w.getString(k * 2), b.f(0), b.f(1), b.f(2), b.f(3)) },
                    List(s.length()) { k -> val x = s.getJSONObject(k); val a = x.getJSONArray("at"); Placed(readSign(x.getJSONObject("sign")), a.f(0), a.f(1), a.f(2), a.f(3), x.getInt("color")) }, p.optBoolean("flat"), p.optInt("bound", -1))
            })
        }
    }
}
