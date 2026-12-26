package com.polemarxos.scanleaf

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.Settings
import com.polemarxos.scanleaf.scan.Langs
import com.polemarxos.scanleaf.ui.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.runtime.Composable
import com.polemarxos.scanleaf.core.*
import com.polemarxos.scanleaf.scan.Pictures
import com.polemarxos.scanleaf.scan.toBitmap
import com.polemarxos.scanleaf.scan.toImg

/**
 * store/screenshots (English) and store/screenshots/el: 1 camera, 2 page, 3 book in the camera, 4 its two pages, 5 documents, 6 search, 7 PDF tools.
 * The photos in store/photos show made-up papers and go through the app like any other photo. PROMO=folder also saves the single steps.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class StoreScreenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun store() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val root = File(System.getProperty("outDir")!!); val shot = Shooter(rule)
        val app = rule.activity.application as Application
        Prefs.setForTest(Settings(autoText = false)); Langs.setForTest(setOf("ell", "eng"))
        val vm = AppVM(app); Demo.fill(vm.store); vm.store.delete("d1"); vm.store.docs.value.forEach { d -> vm.store.edit(d.id, false) { it.copy(folder = "") } }; vm.store.deleteFolder("Εργασία"); vm.store.deleteFolder("Recipes")
        for (lang in listOf("en", "el")) {
            val el = lang == "el"; shot.outDir = File(root, if (el) "store/screenshots/el" else "store/screenshots").apply { mkdirs() }
            fun screen(name: String, promo: Boolean = false, body: @Composable () -> Unit) {
                val to = System.getenv("PROMO"); if (promo && to == null) return
                val keep = shot.outDir; if (promo) shot.outDir = File(to!!).apply { mkdirs() }
                shot.show(lang, false, 1f) { Surface(Modifier.fillMaxSize()) { body() } }
                // The small pictures of the looks come a moment later.
                repeat(4) { Thread.sleep(300); shot.settle() }
                shot.save(if (promo) "$name-$lang" else name); shot.outDir = keep
            }
            fun camera(photo: File, q: List<Quad>, mode: Mode, taken: Int): @Composable () -> Unit {
                val b = Pictures.decode(photo, 2000).asImageBitmap(); val st = CameraState().apply { quads = q }
                return { vm.mode = mode; vm.taken = taken; CameraControls(vm, Host.None, st) { Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            }
            fun scan(photo: File, mode: Mode, n: Int): String {
                vm.startCamera(null); vm.mode = mode; vm.photoTaken(photo.copyTo(File(app.cacheDir, "shot.jpg"), true)); val end = System.currentTimeMillis() + 60_000
                while (vm.store.get(vm.cameraDoc!!)!!.pages.let { p -> p.size != n || p.any { it.rev == 0 || it.id in vm.working } }) { check(System.currentTimeMillis() < end); shot.settle() }
                return vm.cameraDoc!!
            }
            val letter = File(root, "store/photos/letter-$lang.jpg"); val spread = File(root, "store/photos/spread-$lang.jpg")
            fun seen(f: File, book: Boolean) = listOf(Detector.quick(Pictures.decode(f, 640).toImg(), book)!!.quad)
            screen("cam", true, camera(letter, emptyList(), Mode.PAGE, 0)); screen("cam-found", true, camera(letter, seen(letter, false), Mode.PAGE, 0))
            screen("1", body = camera(letter, seen(letter, false), Mode.PAGE, 1))
            screen("book", true, camera(spread, emptyList(), Mode.BOOK, 0)); screen("3", body = camera(spread, seen(spread, true), Mode.BOOK, 0))
            val a = scan(letter, Mode.PAGE, 1); val b = scan(spread, Mode.BOOK, 2)
            val texts = File(root, "store/photos/text-$lang.txt").takeIf { it.exists() }?.readText()?.trim()
            val work = if (el) "Εργασία" else "Work"; val cook = if (el) "Συνταγές" else "Recipes"
            vm.store.addFolder(work); vm.store.addFolder(cook)
            val day = 86_400_000L
            vm.store.edit(a, false) { d -> d.copy(title = if (el) "Βεβαίωση συμμετοχής" else "Certificate of participation", folder = work, created = Demo.NOW, modified = Demo.NOW, pages = d.pages.map { it.copy(text = texts) }) }
            vm.store.edit(b, false) { it.copy(title = if (el) "Ψωμί της Κυριακής" else "Sunday bread", folder = cook, created = Demo.NOW - day, modified = Demo.NOW - day) }
            vm.store.edit("d2", false) { it.copy(title = if (el) "Συμφωνητικό εξοπλισμού" else "Rental agreement", folder = work) }; vm.store.edit("d3", false) { it.copy(title = if (el) "Τιμολόγιο 2026-118" else "Invoice 2026-118") }; vm.store.edit("d4", false) { it.copy(title = if (el) "Κουλουράκια της Ελένης" else "Orange cookies", folder = cook) }
            val p = vm.store.get(a)!!.pages[0]
            System.getenv("PROMO")?.let { to ->
                Filters.apply(Warp.page(Pictures.decode(vm.store.photo(a, p.id), 2000).toImg(), p.quad, 1500), Filter.ORIGINAL).toBitmap().let { Pictures.savePng(it, File(to, "flat-$lang.png")) }
                Pictures.savePng(Pictures.finished(vm.store, vm.store.get(a)!!, p, 1500), File(to, "clean-$lang.png"))
                vm.store.get(b)!!.pages.forEachIndexed { i, x -> Pictures.savePng(Pictures.finished(vm.store, vm.store.get(b)!!, x, 1300), File(to, "book$i-$lang.png")) }
                File(to, "quads-$lang.txt").writeText((listOf(p) + vm.store.get(b)!!.pages).joinToString("\n") { x -> x.quad.points.joinToString(" ") { "${it.x} ${it.y}" } })
            }
            vm.store.editPage(a, p.id, false) { it.copy(signs = listOf(Placed(Demo.sign, 0.72f, 0.845f, 0.26f, -5f, Placed.BLUE))) }
            screen("2") { PageScreen(vm, a, p.id) }
            screen("4") { DocScreen(vm, Host.None, b) }
            screen("5") { HomeScreen(vm, Host.None) }
            screen("6") { HomeScreen(vm, Host.None, startSearch = if (el) "κεραμικης" else "ceramics") }
            screen("7") { ToolsScreen(vm) }
            screen("export", true) { DocScreen(vm, Host.None, a) }
            vm.store.delete(a); vm.store.delete(b); vm.store.deleteFolder(work); vm.store.deleteFolder(cook)
        }
    }
}
