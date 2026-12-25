package com.polemarxos.scanleaf

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.GreekFix
import com.polemarxos.scanleaf.core.Paper
import com.polemarxos.scanleaf.core.Texts
import com.polemarxos.scanleaf.data.PdfSize
import com.polemarxos.scanleaf.data.Store
import com.polemarxos.scanleaf.scan.Pdfs
import com.polemarxos.scanleaf.scan.Pictures
import com.polemarxos.scanleaf.update.Updater
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AppTests {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var store: Store
    private val out = File("build/test-out").apply { mkdirs() }

    @Before fun setUp() { store = Store(app.filesDir); Demo.fill(store) }

    @Test fun storeSurvivesRestart() {
        val again = Store(app.filesDir)
        assertEquals(store.docs.value.map { it.id }, again.docs.value.map { it.id })
        val a = store.get("d1")!!; val b = again.get("d1")!!
        assertEquals(a.pages[0].text, b.pages[0].text)
        assertEquals(a.pages[0].signs[0].sign.lines.size, b.pages[0].signs[0].sign.lines.size)
        assertEquals(a.pages[0].words.size, b.pages[0].words.size)
        assertTrue(a.pages[0].quad.distance(b.pages[0].quad) < 1e-4f)
        assertEquals(listOf("Recipes", "Εργασία"), again.folders.value)
    }

    @Test fun mergeAndExtract() {
        val d = store.merge(listOf("d3", "d2"))!!
        assertEquals(5, d.pages.size); assertNull(store.get("d2"))
        d.pages.forEach { assertTrue(store.result(d.id, it).exists() && store.photo(d.id, it.id).exists()) }
        val n = store.extract(d.id, d.pages.takeLast(2).map { it.id }.toSet(), "part")!!
        assertEquals(3, store.get(d.id)!!.pages.size); assertEquals(2, n.pages.size)
        n.pages.forEach { assertTrue(store.result(n.id, it).exists()) }
        assertNull(store.extract(n.id, n.pages.map { it.id }.toSet(), "all"))
        store.deletePages(n.id, n.pages.map { it.id }.toSet()); assertNull(store.get(n.id))
    }

    @Test fun folders() {
        store.addFolder("εργασία"); assertEquals(2, store.folders.value.size)
        store.renameFolder("Εργασία", "Work"); assertEquals("Work", store.get("d1")!!.folder)
        store.renameFolder("Work", "recipes"); assertEquals("Recipes", store.get("d1")!!.folder); assertEquals(listOf("Recipes"), store.folders.value)
        store.deleteFolder("Recipes"); assertTrue(store.docs.value.all { it.folder.isEmpty() })
    }

    @Test fun backupAndRestore() {
        val zip = ByteArrayOutputStream().also { store.backup(it) }.toByteArray()
        store.delete("d1"); store.deleteFolder("Recipes")
        assertEquals(1, store.restore(ByteArrayInputStream(zip), File(app.cacheDir, "r")))
        assertEquals(4, store.docs.value.size); assertTrue("Recipes" in store.folders.value)
        val d = store.get("d1")!!; assertNotNull(Pictures.thumb(store, d, d.pages[0], 200))
        assertEquals(-1, store.restore(ByteArrayInputStream(ByteArray(50)), File(app.cacheDir, "r")))
        // A zip that tries to write outside its folder.
        val evil = ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> z.putNextEntry(java.util.zip.ZipEntry("docs/../../evil.txt")); z.write(1); z.closeEntry() } }.toByteArray()
        store.restore(ByteArrayInputStream(evil), File(app.cacheDir, "r")); assertFalse(File(app.cacheDir, "evil.txt").exists() || File(app.cacheDir.parentFile, "evil.txt").exists())
    }

    private fun text(f: File, pw: String = "") = PDDocument.load(f, pw).use { PDFTextStripper().getText(it) }

    @Test fun pdfs() {
        val d = store.get("d2")!!
        val open = File(out, "open.pdf"); Pdfs.write(app, store, d, open, Paper.A4, PdfSize.FULL)
        assertEquals(4, Pdfs.count(open)); assertTrue("Rental agreement" in text(open))
        val small = File(out, "small.pdf"); Pdfs.write(app, store, d, small, Paper.FIT, PdfSize.SMALL)
        assertTrue("${small.length()} ${open.length()}", small.length() < open.length() * 0.6)
        val signed = File(out, "signed.pdf"); Pdfs.write(app, store, store.get("d1")!!, signed, Paper.A4, PdfSize.FULL)
        assertTrue("κεραμικής" in text(signed))

        val locked = File(out, "locked.pdf"); Pdfs.write(app, store, d, locked, Paper.A4, PdfSize.MEDIUM, "Κωδ1κός!")
        assertThrows(Pdfs.NeedsPassword::class.java) { Pdfs.count(locked) }
        assertThrows(Pdfs.NeedsPassword::class.java) { Pdfs.count(locked, "no") }
        assertEquals(4, Pdfs.count(locked, "Κωδ1κός!"))
        assertFalse(File(locked.path + ".plain").exists())

        val all = File(out, "merged.pdf"); Pdfs.merge(listOf(signed to "", locked to "Κωδ1κός!", open to ""), all)
        assertEquals(9, Pdfs.count(all)); assertTrue("κεραμικής" in text(all))
        val parts = Pdfs.split(locked, "Κωδ1κός!", Texts.ranges("1, 2-4", 4)!!) { g -> File(out, "part-${g.first}.pdf") }
        assertEquals(listOf(1, 3), parts.map { Pdfs.count(it) })
        val simple = File(out, "simple-lock.pdf"); Pdfs.setPassword(open, "", "abc", simple); assertThrows(Pdfs.NeedsPassword::class.java) { Pdfs.count(simple) }
        val free = File(out, "unlocked.pdf"); Pdfs.setPassword(locked, "Κωδ1κός!", "", free); assertEquals(4, Pdfs.count(free))
    }

    @Test fun turningKeepsSignature() {
        val p = store.get("d1")!!.pages[0]
        val s = p.signs[0]
        val r = s.copy(x = 1 - s.y, y = s.x, width = s.width * p.aspect, angle = s.angle + 90)
        val a = s.ink(p.aspect).lines[0]; val b = r.ink(1 / p.aspect).lines[0]
        a.zip(b).forEach { (u, v) -> assertEquals(1 - u.y, v.x, 0.002f); assertEquals(u.x, v.y, 0.002f) }
    }

    @Test fun filtersKeepSize() {
        val d = store.get("d3")!!; val p = d.pages[0]
        for (f in Filter.entries) { val r = Pictures.render(store, d.id, p.copy(filter = f)); val b: Bitmap = Pictures.decode(store.result(d.id, r), 5000); assertEquals(r.w to r.h, b.width to b.height) }
        assertEquals(210 / 297f, p.aspect, 0.03f)
    }

    @Test fun greekLetters() {
        assertEquals(listOf("τον", "Μάρτιο", "τον", "2019", "Η", "παρούσα", "νόμιμη"), GreekFix.words(listOf("τον", "Μάρτιο", "tov", "2019", "H", "παρούσα", "νόµιµη")))
        assertEquals(listOf("Invoice", "No.", "to", "Kate"), GreekFix.words(listOf("Invoice", "No.", "to", "Kate")))
        assertEquals(listOf("το", "PDF", "Word", "της"), GreekFix.words(listOf("το", "PDF", "Word", "της")))
    }

    @Test fun versions() {
        assertTrue(Updater.isNewer("1.0.10", "1.0.9")); assertFalse(Updater.isNewer("1.0.0", "1.0.0"))
        val top = File("../CHANGES.md").readLines().first { it.startsWith("## ") }.removePrefix("## ").substringBefore(' ')
        assertEquals(BuildConfig.VERSION_NAME, top)
    }

    /** Every text exists in both languages with the same placeholders. */
    @Test fun texts() {
        fun read(dir: String) = Regex("<string name=\"(\\w+)\"[^>]*>(.*?)</string>").findAll(File("src/main/res/$dir/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] } - "app_name"
        val en = read("values"); val el = read("values-el")
        assertEquals(en.keys, el.keys)
        for (k in en.keys) assertEquals(k, Regex("%\\d\\$\\w").findAll(en[k]!!).map { it.value }.toSet(), Regex("%\\d\\$\\w").findAll(el[k]!!).map { it.value }.toSet())
    }

    /** Reflections go out of one photo while scanning, and later from the menu with the same or with another photo; the first photo can be brought back. */
    @Test fun reflectionsGoAway() {
        fun shot(at: Float): File {
            // A dark comic page with four rows of pictures on a light table.
            val b = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888); val cv = android.graphics.Canvas(b); val rnd = java.util.Random(5); val ink = android.graphics.Paint()
            cv.drawColor(android.graphics.Color.rgb(205, 190, 170)); ink.color = android.graphics.Color.rgb(16, 14, 14); cv.drawRect(130f, 140f, 1070f, 1460f, ink)
            for (y in 0..3) for (x in 0..2) for (k in 0..39) {
                val l = 170f + x * 295; val t = 180f + y * 315; val u = if (k == 0) l else l + rnd.nextInt(200); val v = if (k == 0) t else t + rnd.nextInt(230)
                ink.color = android.graphics.Color.rgb(20 + rnd.nextInt(130), 20 + rnd.nextInt(130), 20 + rnd.nextInt(130)); cv.drawRect(u, v, if (k == 0) l + 270 else u + 70, if (k == 0) t + 290 else v + 60, ink)
            }
            val c = at * b.width; val r = b.width * 0.03f
            for (y in 0 until b.height) for (x in (c - 4 * r).toInt().coerceAtLeast(0)..(c + 4 * r).toInt().coerceAtMost(b.width - 1)) {
                val d = (x - c) / r; val add = (330 * kotlin.math.exp(-d * d)).toInt(); val p = b.getPixel(x, y)
                b.setPixel(x, y, android.graphics.Color.rgb(minOf(255, android.graphics.Color.red(p) + add), minOf(255, android.graphics.Color.green(p) + add), minOf(255, android.graphics.Color.blue(p) + add)))
            }
            return File(app.cacheDir, "s$at.jpg").also { Pictures.saveJpeg(b, it, 95) }
        }
        fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 60_000; while (!ok()) { assertTrue("waited for $what", System.currentTimeMillis() < end); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20) } }
        /** White places on the page where the shine was. */
        fun shine(vm: com.polemarxos.scanleaf.ui.AppVM, doc: String, id: String): Int { val b = Pictures.decode(vm.store.photo(doc, id), 1600); val x = (0.40f * b.width).toInt(); return (0 until b.height step 4).count { y -> val p = b.getPixel(x, y); android.graphics.Color.red(p) > 246 && android.graphics.Color.blue(p) > 246 } }
        com.polemarxos.scanleaf.data.Prefs.setForTest(com.polemarxos.scanleaf.data.Settings(autoText = false, glare = true, sheets = false))
        val vm = com.polemarxos.scanleaf.ui.AppVM(app)
        vm.startCamera(null); val before = vm.store.docs.value.size
        vm.photoTaken(shot(0.40f)); assertEquals(1, vm.taken)
        val doc = vm.cameraDoc!!; until("page") { vm.store.get(doc)?.pages?.singleOrNull()?.let { it.rev > 0 && it.id !in vm.working } == true }
        assertEquals(before + 1, vm.store.docs.value.size)
        val id = vm.store.get(doc)!!.pages[0].id; assertTrue(vm.store.before(doc, id).exists()); val clean = shine(vm, doc, id)
        val rev = vm.store.get(doc)!!.pages[0].rev; vm.undoGlare(doc, id); until("undo") { vm.store.get(doc)!!.pages[0].rev > rev && id !in vm.working }
        val old = shine(vm, doc, id); assertTrue("$old -> $clean", old > 100 && clean < old / 4); assertTrue(!vm.store.before(doc, id).exists())
        // From the menu of the page, with its own photo.
        fun rev() = vm.store.get(doc)!!.pages[0].rev
        val r2 = rev(); vm.removeGlare(doc, id); until("menu") { rev() > r2 && id !in vm.working }
        assertTrue(shine(vm, doc, id) < old / 4); assertTrue(vm.store.before(doc, id).exists())
        // Better with a second photo, which works on the first one as it was taken.
        val r3 = rev(); vm.startGlare(doc, id); vm.photoTaken(shot(0.60f)); until("second photo") { rev() > r3 && id !in vm.working }
        shine(vm, doc, id).let { assertTrue("$old -> $it", it < old / 4) }; assertEquals(1, vm.store.get(doc)!!.pages.size); assertTrue(vm.store.before(doc, id).exists())
    }

    /** A page that came out with table around it is found again in its photo. */
    @Test fun wrongPageIsFoundAgain() {
        com.polemarxos.scanleaf.data.Prefs.setForTest(com.polemarxos.scanleaf.data.Settings(autoText = false))
        val vm = com.polemarxos.scanleaf.ui.AppVM(app); vm.startCamera(null); vm.photoTaken(Demo.shot(app.cacheDir))
        fun until(ok: () -> Boolean) { val end = System.currentTimeMillis() + 60_000; while (!ok()) { assertTrue(System.currentTimeMillis() < end); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(20) } }
        val doc = vm.cameraDoc!!; fun page() = vm.store.get(doc)!!.pages.single()
        until { page().rev > 0 && vm.working.isEmpty() }; val right = page().quad
        vm.store.editPage(doc, page().id) { it.copy(quad = com.polemarxos.scanleaf.core.Quad.FULL) }
        val rev = page().rev; vm.findAgain(doc, listOf(page().id)); until { page().rev > rev && vm.working.isEmpty() }
        assertTrue("${page().quad}", page().quad.distance(right) < 0.005f); assertTrue(vm.store.result(vm.store.get(doc)!!.id, page()).exists())
    }
}
