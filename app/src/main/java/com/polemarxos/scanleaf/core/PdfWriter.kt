package com.polemarxos.scanleaf.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.Deflater

/** A word on the page; the box is in fractions (0..1) of the page picture. */
data class Word(val text: String, val l: Float, val t: Float, val r: Float, val b: Float)

/** Pen lines on the page in fractions of width and height; [pen] is a fraction of the page width. */
class Ink(val lines: List<List<Pt>>, val pen: Float, val color: Int)

sealed interface PageImage {
    val w: Int
    val h: Int
    class Jpeg(override val w: Int, override val h: Int, val bytes: ByteArray, val gray: Boolean = false) : PageImage
    /** One bit per point, 1 = white, lines padded to whole bytes. */
    class Bits(override val w: Int, override val h: Int, val bits: ByteArray) : PageImage
}

enum class Paper { A4, LETTER, FIT }

/**
 * Writes a scanned PDF: one picture per page, the read text on top but invisible (so it can be searched and copied),
 * and signatures as real lines. Pages are written one by one, so a long document needs little memory.
 */
class PdfWriter(private val out: OutputStream, private val font: ByteArray, private val title: String, private val paper: Paper, private val date: String) {
    private var at = 0L
    private val offsets = ArrayList<Long>()
    private val pages = ArrayList<Int>()
    private val pagesObj: Int
    private var fontObj = 0

    init {
        raw("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n")
        pagesObj = reserve()
    }

    private fun raw(s: String) = raw(s.toByteArray(Charsets.ISO_8859_1))
    private fun raw(b: ByteArray) { out.write(b); at += b.size }
    private fun reserve(): Int { offsets += -1L; return offsets.size }
    private fun begin(id: Int) { offsets[id - 1] = at; raw("$id 0 obj\n") }
    private fun obj(body: String): Int { val id = reserve(); begin(id); raw("$body\nendobj\n"); return id }
    private fun stream(dict: String, data: ByteArray): Int {
        val id = reserve(); begin(id)
        raw("<<$dict/Length ${data.size}>>\nstream\n"); raw(data); raw("\nendstream\nendobj\n")
        return id
    }
    private fun n(v: Float) = String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

    fun page(img: PageImage, words: List<Word> = emptyList(), ink: List<Ink> = emptyList()) {
        val xobj = when (img) {
            is PageImage.Jpeg -> stream("/Type/XObject/Subtype/Image/Width ${img.w}/Height ${img.h}/BitsPerComponent 8/ColorSpace/${if (img.gray) "DeviceGray" else "DeviceRGB"}/Filter/DCTDecode", img.bytes)
            is PageImage.Bits -> stream("/Type/XObject/Subtype/Image/Width ${img.w}/Height ${img.h}/BitsPerComponent 1/ColorSpace/DeviceGray/Filter/FlateDecode/DecodeParms<</Predictor 15/Colors 1/BitsPerComponent 1/Columns ${img.w}>>", packBits(img))
        }
        val (pw, ph) = size(img.w, img.h, paper)
        val s = minOf(pw / img.w, ph / img.h)
        val iw = img.w * s; val ih = img.h * s
        val x0 = (pw - iw) / 2; val y0 = (ph - ih) / 2
        val c = StringBuilder()
        c.append("q ${n(iw)} 0 0 ${n(ih)} ${n(x0)} ${n(y0)} cm /I Do Q\n")
        for (k in ink) {
            c.append("q 1 J 1 j ${n(k.pen * iw)} w ${n((k.color shr 16 and 255) / 255f)} ${n((k.color shr 8 and 255) / 255f)} ${n((k.color and 255) / 255f)} RG\n")
            for (l in k.lines) {
                if (l.isEmpty()) continue
                fun p(q: Pt) = "${n(x0 + q.x * iw)} ${n(y0 + (1 - q.y) * ih)}"
                c.append(p(l[0])).append(" m ")
                if (l.size < 3) c.append(p(l.last())).append(" l ")
                else {
                    // Smooth curve through the middles of the drawn points.
                    var cur = l[0]
                    for (i in 1 until l.size) {
                        val end = if (i == l.size - 1) l[i] else (l[i] + l[i + 1]) * 0.5f
                        val a = cur + (l[i] - cur) * (2 / 3f); val b = end + (l[i] - end) * (2 / 3f)
                        c.append(p(a)).append(' ').append(p(b)).append(' ').append(p(end)).append(" c ")
                        cur = end
                    }
                }
                c.append("S\n")
            }
            c.append("Q\n")
        }
        if (words.isNotEmpty()) {
            c.append("BT 3 Tr\n")
            for (w in words) {
                val t = w.text.trim()
                val bw = (w.r - w.l) * iw; val bh = (w.b - w.t) * ih
                if (t.isEmpty() || bw <= 0 || bh <= 0) continue
                val stretch = 100 * bw / (t.length * 0.5f * bh)
                c.append("/F ${n(bh)} Tf ${n(stretch)} Tz 1 0 0 1 ${n(x0 + w.l * iw)} ${n(y0 + (1 - w.b) * ih)} Tm <")
                for (ch in t) c.append(String.format(Locale.US, "%04X", ch.code))
                // A space after every word, so copied text keeps its words apart.
                c.append("0020> Tj\n")
            }
            c.append("ET\n")
            if (fontObj == 0) fontObj = writeFont()
        }
        val content = stream("/Filter/FlateDecode", deflate(c.toString().toByteArray(Charsets.ISO_8859_1)))
        val fonts = if (words.isNotEmpty()) "/Font<</F $fontObj 0 R>>" else ""
        pages += obj("<</Type/Page/Parent $pagesObj 0 R/MediaBox[0 0 ${n(pw)} ${n(ph)}]/Resources<</XObject<</I $xobj 0 R>>$fonts>>/Contents $content 0 R>>")
    }

    fun finish() {
        begin(pagesObj)
        raw("<</Type/Pages/Count ${pages.size}/Kids[${pages.joinToString(" ") { "$it 0 R" }}]>>\nendobj\n")
        val root = obj("<</Type/Catalog/Pages $pagesObj 0 R/ViewerPreferences<</DisplayDocTitle true>>>>")
        val hex = "FEFF" + title.map { String.format(Locale.US, "%04X", it.code) }.joinToString("")
        val info = obj("<</Title<$hex>/Creator(ScanLeaf)/Producer(ScanLeaf)/CreationDate(D:$date)/ModDate(D:$date)>>")
        val xref = at
        val id = java.security.MessageDigest.getInstance("MD5").digest("$title$date$at".toByteArray()).joinToString("") { "%02X".format(it) }
        raw("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        for (o in offsets) raw(String.format(Locale.US, "%010d 00000 n \n", o))
        raw("trailer\n<</Size ${offsets.size + 1}/Root $root 0 R/Info $info 0 R/ID[<$id><$id>]>>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    /** One font with empty glyphs stands for every letter of every language; the letters are in the ToUnicode table. */
    private fun writeFont(): Int {
        val file = stream("/Length1 ${font.size}/Filter/FlateDecode", deflate(font))
        val desc = obj("<</Type/FontDescriptor/FontName/GlyphLessFont/Flags 5/FontBBox[0 0 500 1000]/ItalicAngle 0/Ascent 1000/Descent -1/CapHeight 1000/StemV 80/FontFile2 $file 0 R>>")
        val gids = ByteArray(65536 * 2) { if (it % 2 == 1) 1 else 0 }
        val map = stream("/Filter/FlateDecode", deflate(gids))
        val cid = obj("<</Type/Font/Subtype/CIDFontType2/BaseFont/GlyphLessFont/CIDToGIDMap $map 0 R/CIDSystemInfo<</Registry(Adobe)/Ordering(Identity)/Supplement 0>>/FontDescriptor $desc 0 R/DW 500>>")
        val uni = stream("", ("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n/CIDSystemInfo\n<<\n/Registry (Adobe)\n/Ordering (UCS)\n/Supplement 0\n>> def\n" +
            "/CMapName /Adobe-Identify-UCS def\n/CMapType 2 def\n1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n1 beginbfrange\n<0000> <FFFF> <0000>\nendbfrange\nendcmap\n" +
            "CMapName currentdict /CMap defineresource pop\nend\nend\n").toByteArray())
        return obj("<</Type/Font/Subtype/Type0/BaseFont/GlyphLessFont/Encoding/Identity-H/DescendantFonts[$cid 0 R]/ToUnicode $uni 0 R>>")
    }

    private fun packBits(img: PageImage.Bits): ByteArray {
        val row = (img.w + 7) / 8
        val o = ByteArray((row + 1) * img.h)
        for (y in 0 until img.h) {
            o[y * (row + 1)] = 2
            for (x in 0 until row) {
                val up = if (y > 0) img.bits[(y - 1) * row + x] else 0
                o[y * (row + 1) + 1 + x] = (img.bits[y * row + x] - up).toByte()
            }
        }
        return deflate(o)
    }

    private fun deflate(b: ByteArray): ByteArray {
        val d = Deflater(9); d.setInput(b); d.finish()
        val o = ByteArrayOutputStream(); val buf = ByteArray(32768)
        while (!d.finished()) o.write(buf, 0, d.deflate(buf))
        d.end()
        return o.toByteArray()
    }

    companion object {
        /** Page size in points. The paper turns with the picture. FIT: the page has the picture's shape, inside A4. */
        fun size(w: Int, h: Int, paper: Paper): Pair<Float, Float> {
            val (a, b) = if (paper == Paper.LETTER) 612f to 792f else 595.276f to 841.89f
            val (pw, ph) = if (w > h) b to a else a to b
            if (paper != Paper.FIT) return pw to ph
            val s = minOf(pw / w, ph / h)
            return w * s to h * s
        }
    }
}
