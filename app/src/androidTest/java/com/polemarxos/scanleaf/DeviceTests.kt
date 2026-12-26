package com.polemarxos.scanleaf

import android.Manifest
import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.polemarxos.scanleaf.core.Filter
import com.polemarxos.scanleaf.core.Paper
import com.polemarxos.scanleaf.core.Texts
import com.polemarxos.scanleaf.data.PdfSize
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.Store
import com.polemarxos.scanleaf.scan.Files
import com.polemarxos.scanleaf.scan.Langs
import com.polemarxos.scanleaf.scan.Ocr
import com.polemarxos.scanleaf.scan.Pdfs
import com.polemarxos.scanleaf.scan.Pictures
import com.polemarxos.scanleaf.ui.AppVM
import com.polemarxos.scanleaf.ui.Format
import com.polemarxos.scanleaf.ui.Host
import com.polemarxos.scanleaf.ui.Mode
import com.polemarxos.scanleaf.ui.Screen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What a JVM cannot do: the real camera, text reader, PDF display and saving. Runs on the shrunk release build. */
@RunWith(AndroidJUnit4::class)
class DeviceTests {
    @get:Rule val camera: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val shots = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }

    @Before fun languages() = runBlocking { for (l in Langs.all.take(2)) if (l.code !in Langs.installed.value) Langs.download(l) {} }

    /** The emulator's own home screen sometimes hangs and its window covers the app. */
    private fun clear() { repeat(3) { val w = device.findObject(By.res("android:id/aerr_wait")) ?: return; w.click(); Thread.sleep(800) } }
    private fun snap(name: String) { clear(); device.waitForIdle(); Thread.sleep(700); device.takeScreenshot(File(shots, "$name.png")) }
    private fun until(what: String, ms: Long = 60_000, ok: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!ok()) { assertTrue("waited for: $what", System.currentTimeMillis() < end); Thread.sleep(200) } }

    @Test fun readsGreek() {
        val store = Store(File(app.cacheDir, "t1").apply { deleteRecursively(); mkdirs() })
        Demo.fill(store)
        val d = store.get("d1")!!
        val r = Ocr.read(Pictures.decode(store.result("d1", d.pages[0]), Pictures.PAGE_SIDE))
        assertTrue(r.text, Texts.matches("βεβαιωση συμμετοχης εργαστηριο κεραμικης πολιτιστικο κεντρο 2026", r.text))
        assertTrue(r.words.all { it.l in 0f..1f && it.r in 0f..1f && it.b > it.t })
        // Black and white, stored as PNG, must read as well.
        val bw = Pictures.render(store, "d1", d.pages[0].copy(filter = Filter.BW))
        assertTrue(Texts.matches("εργαστηριο κεραμικης", Ocr.read(Pictures.decode(store.result("d1", bw), Pictures.PAGE_SIDE)).text))
    }

    @Test fun pdfOnDevice() {
        val dir = File(app.cacheDir, "t2").apply { deleteRecursively(); mkdirs() }
        val store = Store(dir); Demo.fill(store)
        val f = File(dir, "a.pdf"); Pdfs.write(app, store, store.get("d2")!!, f, Paper.A4, PdfSize.FULL, "κωδ1κός")
        assertThrows(Pdfs.NeedsPassword::class.java) { Pdfs.count(f) }
        var n = 0; var dark = 0
        Pdfs.pictures(f, "κωδ1κός", File(dir, "open.pdf")) { _, all, b -> n++; assertEquals(4, all); for (x in 0 until b.width step 5) for (y in 0 until b.height step 5) if (b.getPixel(x, y) and 255 < 90) dark++ }
        assertEquals(4, n); assertTrue("ink $dark", dark > 500)
        val m = File(dir, "m.pdf"); Pdfs.merge(listOf(f to "κωδ1κός", f to "κωδ1κός"), m); assertEquals(8, Pdfs.count(m))
        assertEquals(2, Pdfs.split(m, "", listOf(1..3, 4..8)) { g -> File(dir, "p${g.first}.pdf") }.size)
        val a = Files.save(app, m, "ScanLeaf test.pdf", "application/pdf"); val b = Files.save(app, m, "ScanLeaf test.pdf", "application/pdf")
        assertNotEquals(a, b)
    }

    /** From photo to searchable PDF through the app itself, then every main screen. */
    @Test fun wholeApp() {
        Prefs.update { it.copy(autoShoot = false, autoUpdate = false) }
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            lateinit var vm: AppVM
            s.onActivity { vm = ViewModelProvider(it)[AppVM::class.java]; vm.store.docs.value.forEach { d -> vm.store.delete(d.id) } }
            snap("01-empty")
            assertTrue("the network runs on the phone", com.polemarxos.scanleaf.core.PageNet.ready)
            s.onActivity { vm.mode = Mode.PAGE; vm.photoTaken(Demo.shot(app.cacheDir)) }
            until("page ready and read") { vm.store.docs.value.singleOrNull()?.pages?.singleOrNull()?.text != null }
            val d = vm.store.docs.value.single()
            assertTrue(d.pages[0].quad.toString(), d.pages[0].quad.distance(Demo.tilt) < 0.02f)
            assertTrue(d.pages[0].text!!, Texts.matches("κεραμικης", d.text))
            snap("02-home")
            s.onActivity { vm.open(Screen.Document(d.id)) }; snap("03-document")
            s.onActivity { vm.open(Screen.PageView(d.id, d.pages[0].id)) }; Thread.sleep(2500); snap("04-page")
            s.onActivity { vm.open(Screen.Crop(d.id, d.pages[0].id)) }; Thread.sleep(1500); snap("05-crop"); s.onActivity { vm.back() }
            s.onActivity { vm.rotate(d.id, d.pages[0].id) }
            until("turned") { vm.store.get(d.id)!!.pages[0].let { it.rotation == 90 && it.w > it.h } }
            s.onActivity { vm.home(); vm.open(Screen.TextView(d.id)) }; until("read again") { vm.store.get(d.id)!!.pages[0].text != null }; snap("06-text")
            var sent: List<File>? = null
            s.onActivity { vm.export(vm.store.get(d.id)!!, Format.PDF, Paper.A4, PdfSize.FULL, "", true, object : Host { override fun share(files: List<File>, mime: String) { sent = files } }) }
            until("export") { sent != null }; assertEquals(1, Pdfs.count(sent!![0]))
            s.onActivity { vm.importPdf(android.net.Uri.fromFile(sent!![0])) }
            until("tool") { vm.toolFiles.size == 1 && vm.progress == null }; snap("07-edit-pdf")
            s.onActivity { vm.pdfToDocument(vm.toolFiles[0]) }; until("pdf opened") { vm.store.docs.value.size == 2 && vm.progress == null }; snap("08-from-pdf")

            // Card: two photos, one A4 page.
            s.onActivity { vm.home(); vm.startCamera(null); vm.mode = Mode.CARD; vm.photoTaken(Demo.shot(app.cacheDir)) }
            until("side 1") { vm.card.size == 1 }
            s.onActivity { vm.photoTaken(Demo.shot(File(app.cacheDir, "b"))) }; until("corners") { vm.top == Screen.CardCrop }; Thread.sleep(1500); snap("09-card")
            s.onActivity { vm.finishCard((0 until vm.card.size).map { vm.card[it] }) }; until("card page") { vm.top is Screen.Document && vm.progress == null }; snap("10-card-page")

            // Two sheets in one photo: two pages, each with its own text. Then one of them cut in two by hand.
            s.onActivity { vm.home(); vm.startCamera(null); vm.mode = Mode.PAGE; vm.photoTaken(File(app.cacheDir, "two.jpg").also { Pictures.saveJpeg(Demo.pairPhoto(), it) }); }
            until("two sheets") { vm.cameraDoc?.let { id -> vm.store.get(id)?.pages?.let { it.size == 2 && it.all { p -> p.text != null } } } == true }
            val two = vm.store.get(vm.cameraDoc!!)!!
            assertTrue(two.pages[0].text!!, Texts.matches("κεραμικης", two.pages[0].text!!)); assertTrue(two.pages[1].text!!, Texts.matches("ζαχαρη", two.pages[1].text!!))
            assertFalse(Texts.matches("ζαχαρη", two.pages[0].text!!))
            s.onActivity { vm.finishCamera() }; snap("10b-two-sheets")
            s.onActivity { vm.splitPage(two.id, two.pages[0].id) }; until("split") { vm.store.get(two.id)!!.pages.size == 3 }

            // Book: one photo, two pages.
            s.onActivity { vm.home(); vm.startCamera(null); vm.mode = Mode.BOOK; vm.photoTaken(File(app.cacheDir, "book.jpg").also { Pictures.saveJpeg(Demo.bookPhoto(), it) }); vm.finishCamera() }
            until("two pages") { vm.store.get(vm.cameraDoc!!)?.pages?.let { it.size == 2 && it.all { p -> p.text != null } } == true }
            vm.store.get(vm.cameraDoc!!)!!.pages.let { (l, r) -> assertTrue(l.text!!, Texts.matches("κεραμικης", l.text!!)); assertTrue(r.text!!, Texts.matches("ζαχαρη", r.text!!)); assertFalse(l.text!!, Texts.matches("ζαχαρη", l.text!!)) }
            until("everything read") { vm.reading.isEmpty() && vm.working.isEmpty() }; Thread.sleep(2500)
            assertEquals(vm.cameraDoc, (vm.top as? Screen.Document)?.doc); snap("10c-book")
            // The picture that is tapped opens, not the one looked at before.
            val book = vm.store.get(vm.cameraDoc!!)!!
            for (i in listOf(0, 1, 0, 1)) {
                clear(); val pic = device.wait(Until.findObject(By.desc(app.getString(R.string.page_of, i + 1, 2))), 15_000)
                assertNotNull("picture ${i + 1}", pic); pic.click(); until("page ${i + 1}") { vm.top is Screen.PageView }; Thread.sleep(1200)
                assertEquals(book.pages[i].id, (vm.top as Screen.PageView).page)
                assertNotNull("title ${i + 1}", device.wait(Until.findObject(By.text(app.getString(R.string.page_of, i + 1, 2))), 5_000))
                s.onActivity { vm.back() }; Thread.sleep(800)
            }

            // The real camera of the emulator.
            s.onActivity { vm.home(); vm.startCamera(null) }
            Thread.sleep(6000); snap("11-camera")
            val before = vm.store.docs.value.size
            // A tap on the live picture (the window of the emulator's room, or bare floor) must not disturb anything.
            clear(); device.click(device.displayWidth / 8, device.displayHeight / 2); Thread.sleep(2500); snap("11b-tapped")
            clear(); val button = device.wait(Until.findObject(By.desc(app.getString(R.string.take_photo))), 10_000)
            assertNotNull("shutter", button); button.click()
            until("photo") { vm.taken == 1 }; until("photo page") { vm.store.docs.value.size == before + 1 && vm.store.docs.value.all { d2 -> d2.pages.all { it.rev > 0 } } }
            snap("12-camera-after"); s.onActivity { vm.finishCamera() }; snap("13-photo")
            // By itself: the scene of the newer emulator has a steady window that looks like a page.
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                Prefs.update { it.copy(autoShoot = true) }
                s.onActivity { vm.home(); vm.startCamera(null) }; until("automatic photo", 90_000) { vm.taken > 0 }
                Thread.sleep(6000); assertEquals("the same page is taken once", 1, vm.taken); s.onActivity { vm.finishCamera() }
            }
            s.onActivity { vm.home(); vm.open(Screen.Settings) }; snap("14-settings")
            s.recreate(); snap("15-after-recreate")
        }
    }
}
