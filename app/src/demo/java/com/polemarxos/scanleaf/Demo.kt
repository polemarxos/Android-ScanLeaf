package com.polemarxos.scanleaf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.Placed
import com.polemarxos.scanleaf.core.Pt
import com.polemarxos.scanleaf.core.Quad
import com.polemarxos.scanleaf.core.Signature
import com.polemarxos.scanleaf.core.Word
import com.polemarxos.scanleaf.data.Doc
import com.polemarxos.scanleaf.data.Page
import com.polemarxos.scanleaf.data.Store
import com.polemarxos.scanleaf.scan.Pictures
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/** Invented papers, photographed on a table, for the screenshots. */
object Demo {
    const val NOW = 1_797_000_000_000L
    /** An A4 page as a phone camera held a little askew sees it. */
    val tilt: Quad = run {
        val a = Math.toRadians(17.0); val b = Math.toRadians(-8.0); val r = Math.toRadians(3.0); val f = 0.75 * 2000
        fun see(x0: Double, y0: Double): Pt {
            val x = x0 * cos(r) - y0 * sin(r); val y1 = x0 * sin(r) + y0 * cos(r)
            val y = y1 * cos(a); val z1 = y1 * sin(a)
            val z = 300 + z1 * cos(b) - x * sin(b); val xx = x * cos(b) + z1 * sin(b)
            return Pt(((xx * f / z + 750) / 1500).toFloat(), ((y * f / z + 1000) / 2000).toFloat())
        }
        Quad(see(-105.0, -148.5), see(105.0, -148.5), see(105.0, 148.5), see(-105.0, 148.5))
    }

    private fun paper(title: String, lines: List<String>, tint: Int = Color.WHITE, table: Boolean = false): Bitmap {
        val b = Bitmap.createBitmap(1050, 1485, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(tint)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B2A33.toInt(); typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); textSize = 50f }
        c.drawText(title, 100f, 190f, p)
        p.color = 0xFF0B7A53.toInt(); c.drawRect(100f, 220f, 330f, 227f, p)
        p.color = 0xFF2B343A.toInt(); p.typeface = Typeface.SERIF; p.textSize = 32f
        lines.forEachIndexed { i, l -> c.drawText(l, 100f, 320f + i * 54f, p) }
        if (table) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f; val y = 380f + lines.size * 54f
            for (k in 0..5) c.drawLine(100f, y + k * 60, 950f, y + k * 60, p)
            for (x in listOf(100f, 560f, 760f, 950f)) c.drawLine(x, y, x, y + 300, p)
        }
        return b
    }

    fun photo(page: Bitmap, q: Quad = tilt, wood: Int = 0xFF6B4A33.toInt()): Bitmap {
        val w = 1500; val h = 2000
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawColor(wood)
        p.color = 0x22000000; p.strokeWidth = 5f
        for (i in 0 until 60) c.drawLine(0f, i * 36f + 12 * sin(i * 1.7f), w.toFloat(), i * 36f + 20 * cos(i * 0.9f), p)
        val s = q.scale(w.toFloat(), h.toFloat())
        val m = Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, page.width.toFloat(), 0f, page.width.toFloat(), page.height.toFloat(), 0f, page.height.toFloat()), 0, s.points.flatMap { listOf(it.x, it.y) }.toFloatArray(), 0, 4) }
        p.color = Color.WHITE
        c.drawBitmap(page, m, p)
        // Light from one side and the shadow of a hand.
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0x00000000, 0x70000000, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = RadialGradient(1150f, 1500f, 620f, 0x66000000, 0x00000000, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        return b
    }

    val sign = Signature("demo", listOf(
        (0..60).map { t -> val a = t / 60f; Pt(a * 0.8f, 0.5f - 0.42f * sin(a * 21f) * (1 - a * 0.7f)) },
        (0..16).map { t -> val a = t / 16f; Pt(0.1f + a * 0.9f, 0.92f - 0.14f * sin(a * 3f)) }), 2.6f)

    val letter = paper("Βεβαίωση συμμετοχής", listOf("Βεβαιώνεται ότι η ομάδα πήρε μέρος στο", "εργαστήριο κεραμικής που έγινε στο", "Πολιτιστικό Κέντρο, από 3 έως 7", "Νοεμβρίου 2026.", "", "Διάρκεια: 20 ώρες", "Αριθμός συμμετεχόντων: 14", "", "Η βεβαίωση χορηγείται για κάθε χρήση."))
    private val invoice = paper("Invoice 2026-118", listOf("Garden Tools Ltd", "Date: 12 December 2026", "", "Thank you for your order."), table = true)
    private val recipe = paper("Κουλουράκια", listOf("250 γρ. βούτυρο", "1 κούπα ζάχαρη", "3 αυγά", "Ξύσμα από 2 πορτοκάλια", "1 κιλό αλεύρι", "", "Ψήνουμε στους 180 βαθμούς", "για 20 λεπτά."), 0xFFF6EFDC.toInt())
    private val lease = paper("Rental agreement", List(18) { i -> "${i + 1}.  " + listOf("The equipment is returned clean.", "Payment is due on the first day.", "Both sides keep one copy.")[i % 3] })

    fun words(t: String) = t.split(" ").mapIndexed { i, w -> Word(w, 0.1f + i % 4 * 0.2f, 0.1f + i / 4 * 0.05f, 0.28f + i % 4 * 0.2f, 0.13f + i / 4 * 0.05f) }

    fun fill(store: Store) {
        store.addFolder("Εργασία"); store.addFolder("Recipes"); store.addSign(sign)
        fun doc(id: String, title: String, folder: String, age: Int, pages: List<Triple<Bitmap, Filter, String?>>) {
            store.docDir(id).mkdirs()
            val ps = pages.mapIndexed { i, (b, f, t) ->
                val p = Page("${id}p$i", tilt, 0, f, text = t, words = t?.let { words(it) }.orEmpty())
                Pictures.saveJpeg(photo(b), store.photo(id, p.id)); Pictures.render(store, id, p)
            }
            store.put(Doc(id, title, folder, NOW - age * 86_400_000L, NOW - age * 86_400_000L, ps), touch = false)
        }
        doc("d1", "Βεβαίωση συμμετοχής", "Εργασία", 0, listOf(Triple(letter, Filter.CLEAN, "Βεβαίωση συμμετοχής\nΒεβαιώνεται ότι η ομάδα πήρε μέρος στο εργαστήριο κεραμικής που έγινε στο Πολιτιστικό Κέντρο.")))
        store.editPage("d1", "d1p0", false) { it.copy(signs = listOf(Placed(sign, 0.66f, 0.8f, 0.34f, -6f, Placed.BLUE))) }
        doc("d2", "Rental agreement", "Εργασία", 1, listOf(Triple(lease, Filter.CLEAN, "Rental agreement"), Triple(lease, Filter.BW, ""), Triple(invoice, Filter.GRAY, null), Triple(recipe, Filter.NO_SHADOWS, null)))
        doc("d3", "Invoice 2026-118", "", 6, listOf(Triple(invoice, Filter.CLEAN, "Invoice 2026-118 Garden Tools Ltd")))
        doc("d4", "Κουλουράκια της Ελένης", "Recipes", 12, listOf(Triple(recipe, Filter.NO_SHADOWS, "Κουλουράκια 250 γρ. βούτυρο")))
    }

    /** Two sheets side by side on the table. */
    val pair = listOf(Quad(Pt(0.05f, 0.30f), Pt(0.48f, 0.29f), Pt(0.475f, 0.745f), Pt(0.04f, 0.75f)), Quad(Pt(0.53f, 0.29f), Pt(0.955f, 0.305f), Pt(0.965f, 0.755f), Pt(0.525f, 0.745f)))

    fun pairPhoto(): Bitmap {
        val b = photo(letter, pair[0])
        val s = pair[1].scale(b.width.toFloat(), b.height.toFloat())
        val m = Matrix().apply { setPolyToPoly(floatArrayOf(0f, 0f, recipe.width.toFloat(), 0f, recipe.width.toFloat(), recipe.height.toFloat(), 0f, recipe.height.toFloat()), 0, s.points.flatMap { listOf(it.x, it.y) }.toFloatArray(), 0, 4) }
        Canvas(b).drawBitmap(recipe, m, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return b
    }

    /** The same two sheets edge to edge, like an open book. */
    val spread = Quad(Pt(0.05f, 0.29f), Pt(0.95f, 0.30f), Pt(0.96f, 0.75f), Pt(0.04f, 0.745f))

    fun bookPhoto(): Bitmap {
        val both = Bitmap.createBitmap(letter.width * 2, letter.height, Bitmap.Config.ARGB_8888)
        Canvas(both).apply {
            drawBitmap(letter, 0f, 0f, null); drawBitmap(recipe, letter.width.toFloat(), 0f, null)
            val x = letter.width.toFloat(); val p = Paint()
            p.shader = LinearGradient(x - 170f, 0f, x, 0f, 0x00000000, 0x99000000.toInt(), Shader.TileMode.CLAMP); drawRect(x - 170f, 0f, x, letter.height.toFloat(), p)
            p.shader = LinearGradient(x, 0f, x + 170f, 0f, 0x99000000.toInt(), 0x00000000, Shader.TileMode.CLAMP); drawRect(x, 0f, x + 170f, letter.height.toFloat(), p)
        }
        return photo(both, spread)
    }

    fun shot(cache: File): File = File(cache, "shot/demo.jpg").also { Pictures.saveJpeg(photo(letter), it) }
}
