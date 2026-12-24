package com.polemarxos.scanleaf.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.PageImage
import com.polemarxos.scanleaf.core.Paper
import com.polemarxos.scanleaf.core.PdfWriter
import com.polemarxos.scanleaf.data.Doc
import com.polemarxos.scanleaf.data.PdfSize
import com.polemarxos.scanleaf.data.Store
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Making PDFs from documents, and working on PDFs from elsewhere. */
object Pdfs {
    fun init(c: Context) = PDFBoxResourceLoader.init(c.applicationContext)

    class NeedsPassword : IOException("password")

    private fun date(ms: Long): String {
        val s = SimpleDateFormat("yyyyMMddHHmmssZ", Locale.US).format(Date(ms))
        return s.dropLast(2) + "'" + s.takeLast(2) + "'"
    }

    /** Writes the document. [password] empty = open for everyone. */
    fun write(c: Context, store: Store, doc: Doc, out: File, paper: Paper, size: PdfSize, password: String = "", step: (Int) -> Unit = {}) {
        val plain = if (password.isEmpty()) out else File(out.path + ".plain")
        try {
            plain.outputStream().buffered().use { o ->
                val font = c.resources.openRawResource(R.raw.glyphless).use { it.readBytes() }
                val pdf = PdfWriter(o, font, doc.title, paper, date(System.currentTimeMillis()))
                doc.pages.forEachIndexed { i, p ->
                    step(i)
                    pdf.page(image(store, doc, i, size), p.words, p.signs.map { it.ink(p.aspect) })
                }
                pdf.finish()
            }
            if (password.isNotEmpty()) PDDocument.load(plain, MemoryUsageSetting.setupTempFileOnly()).use { d -> protect(d, password); d.save(out) }
        } finally { if (plain != out) plain.delete() }
    }

    private fun image(store: Store, doc: Doc, i: Int, size: PdfSize): PageImage {
        val p = doc.pages[i]
        val f = store.result(doc.id, p)
        if (p.filter == Filter.BW) {
            val b = Pictures.decode(f, Pictures.PAGE_SIDE)
            val row = (b.width + 7) / 8; val bits = ByteArray(row * b.height); val line = IntArray(b.width)
            for (y in 0 until b.height) {
                b.getPixels(line, 0, b.width, 0, y, b.width, 1)
                for (x in line.indices) if (line[x] and 255 > 127) bits[y * row + (x shr 3)] = (bits[y * row + (x shr 3)].toInt() or (128 shr (x and 7))).toByte()
            }
            return PageImage.Bits(b.width, b.height, bits)
        }
        val (side, quality) = when (size) { PdfSize.FULL -> return PageImage.Jpeg(p.w, p.h, f.readBytes()); PdfSize.MEDIUM -> 1950 to 72; PdfSize.SMALL -> 1400 to 52 }
        val b = Pictures.decode(f, side)
        val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, quality, o)
        return PageImage.Jpeg(b.width, b.height, o.toByteArray())
    }

    private fun protect(d: PDDocument, password: String) {
        val policy = StandardProtectionPolicy(password, password, AccessPermission())
        policy.encryptionKeyLength = 256
        policy.isPreferAES = true
        d.protect(policy)
    }

    private fun open(f: File, password: String): PDDocument = try {
        PDDocument.load(f, password, MemoryUsageSetting.setupTempFileOnly()).also { it.isAllSecurityToBeRemoved = true }
    } catch (e: InvalidPasswordException) { throw NeedsPassword() }

    /** Number of pages. Throws [NeedsPassword] when it is locked. */
    fun count(f: File, password: String = "") = open(f, password).use { it.numberOfPages }

    fun merge(files: List<Pair<File, String>>, out: File) {
        val docs = ArrayList<PDDocument>()
        try {
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { all ->
                val m = PDFMergerUtility()
                for ((f, pw) in files) { val d = open(f, pw); docs += d; m.appendDocument(all, d) }
                all.save(out)
            }
        } finally { docs.forEach { runCatching { it.close() } } }
    }

    /** One file for each group of pages (from 1). */
    fun split(f: File, password: String, groups: List<IntRange>, target: (IntRange) -> File): List<File> = open(f, password).use { src ->
        groups.map { g ->
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { d ->
                for (n in g) d.importPage(src.getPage(n - 1)).also { it.resources = src.getPage(n - 1).resources }
                target(g).also { d.save(it) }
            }
        }
    }

    /** Adds a password, or removes it when [password] is empty. */
    fun setPassword(f: File, old: String, password: String, out: File) = open(f, old).use { d ->
        if (password.isNotEmpty()) protect(d, password)
        d.save(out)
    }

    /** The pages of any PDF as pictures. */
    fun pictures(f: File, password: String, temp: File, each: (Int, Int, Bitmap) -> Unit) {
        val open = if (password.isEmpty()) f else temp.also { setPassword(f, password, "", it) }
        try {
            ParcelFileDescriptor.open(open, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    for (i in 0 until r.pageCount) r.openPage(i).use { p ->
                        val s = min(4f, 2600f / max(p.width, p.height))
                        val b = Bitmap.createBitmap(max(1, (p.width * s).toInt()), max(1, (p.height * s).toInt()), Bitmap.Config.ARGB_8888)
                        Canvas(b).drawColor(Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        each(i, r.pageCount, b)
                    }
                }
            }
        } catch (e: SecurityException) { throw NeedsPassword() } finally { if (open != f) open.delete() }
    }

    /** Copies a picked file into the app's cache. */
    fun fetch(c: Context, u: Uri, to: File): File {
        to.parentFile!!.mkdirs()
        (c.contentResolver.openInputStream(u) ?: throw IOException("cannot open")).use { i -> to.outputStream().use { i.copyTo(it) } }
        return to
    }
}
