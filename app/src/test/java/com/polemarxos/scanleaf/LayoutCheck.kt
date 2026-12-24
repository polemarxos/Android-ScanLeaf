package com.polemarxos.scanleaf

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.Settings
import com.polemarxos.scanleaf.scan.Langs
import com.polemarxos.scanleaf.ui.*
import com.polemarxos.scanleaf.update.Updater
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * GUI check: every screen and window at 320 dp with 130 % text, English + Greek, light + dark.
 *   ./gradlew testDebugUnitTest -Pscreenshots --tests '*LayoutCheck'   → PNGs in app/build/layout
 * Without -Pscreenshots everything is still drawn (finds crashes).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h760dp-xhdpi")
open class LayoutCheck {
    open val lang = "en"
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var vm: AppVM

    @Before fun setUp() {
        val app = rule.activity.application as Application
        vm = AppVM(app)
        Prefs.setForTest(Settings())
        Demo.fill(vm.store)
    }

    @Test fun launcherIcon() {
        val px = 432
        for (bg in listOf(0xFF24405A, 0xFFDDE8EE)) {
            val b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
            c.drawColor(bg.toInt())
            rule.activity.getDrawable(R.drawable.ic_launcher_foreground)!!.apply { setBounds(0, 0, px, px); draw(c) }
            if (System.getProperty("screenshots") == "true") File(System.getProperty("outDir"), "app/build/layout").apply { mkdirs() }.let { File(it, "icon-${bg == 0xFF24405A}.png") }.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun allScreens() {
        val shot = Shooter(rule)
        val h = Host.None
        for (dark in listOf(false, true)) {
            val tag = "$lang-${if (dark) "dark" else "light"}"
            fun screen(name: String, dialog: Boolean = false, body: @Composable () -> Unit) {
                shot.show(lang, dark, 1.3f) { val c = LocalContext.current; vm.text = { id, a -> c.getString(id, *a) }; Surface(Modifier.fillMaxSize()) { body() } }
                if (dialog) shot.saveDialog("$tag-$name") else shot.save("$tag-$name")
            }
            Langs.setForTest(setOf("ell", "eng"))
            screen("home") { HomeScreen(vm, h) }
            screen("home-search") { HomeScreen(vm, h, startSearch = "κεραμικης") }
            screen("home-nothing") { HomeScreen(vm, h, startSearch = "xyz") }
            screen("home-selected") { HomeScreen(vm, h, setOf("d1", "d3")) }
            for (m in Mode.entries) {
                val st = CameraState().apply { quads = listOf(if (m == Mode.BOOK) Demo.spread else Demo.tilt); hold = if (m == Mode.PAGE) 0.6f else 0f }
                vm.mode = m; vm.taken = if (m == Mode.PAGE) 3 else 0
                screen("camera-${m.name.lowercase()}") { CameraControls(vm, h, st) { Image((if (m == Mode.BOOK) Demo.bookPhoto() else Demo.photo(Demo.letter)).asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            }
            vm.mode = Mode.PAGE; vm.taken = 0
            screen("camera-two") { CameraControls(vm, h, CameraState().apply { quads = Demo.pair }) { Image(Demo.pairPhoto().asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            com.polemarxos.scanleaf.data.Prefs.update { it.copy(glare = true) }
            screen("camera-second") { CameraControls(vm, h, CameraState().apply { quads = Demo.pair.take(1) }) { Image(Demo.pairPhoto().asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            com.polemarxos.scanleaf.data.Prefs.update { it.copy(glare = false) }
            screen("camera-picked") { CameraControls(vm, h, CameraState().apply { quads = Demo.pair.take(1); picked = true }) { Image(Demo.pairPhoto().asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
            screen("doc") { DocScreen(vm, h, "d2") }
            screen("doc-selected") { DocScreen(vm, h, "d2", setOf("d2p1", "d2p2")) }
            screen("doc-export", true) { DocScreen(vm, h, "d1", startAsk = "export") }
            screen("doc-extract", true) { DocScreen(vm, h, "d2", setOf("d2p1"), "extract") }
            screen("page") { PageScreen(vm, "d1", "d1p0") }
            screen("crop") { CropScreen(vm, "d1", "d1p0") }
            screen("crop-held") { CropEditor(Demo.photo(Demo.letter), Demo.tilt, 1) {} }
            screen("sign") { SignScreen(vm, "d1", "d1p0") }
            screen("sign-pad", true) { SignPad({}) {} }
            screen("text") { TextScreen(vm, h, "d2") }
            screen("languages") { LanguagesScreen(vm) }
            Langs.setForTest(emptySet())
            screen("text-first") { TextScreen(vm, h, "d1") }
            screen("tools") { ToolsScreen(vm) }
            val f = File("x")
            for (k in ToolKind.entries) {
                vm.toolAsDocument = false; vm.toolFiles.clear()
                vm.toolFiles += ToolFile("a", "Rental agreement signed copy 2026.pdf", f, 12, if (k == ToolKind.PASSWORD) "x" else "")
                if (k == ToolKind.MERGE) { vm.toolFiles += ToolFile("b", "Invoice.pdf", f, 1); vm.toolFiles += ToolFile("c", "Τιμολόγιο.pdf", f, 0, locked = true) }
                screen("tool-${k.name.lowercase()}") { ToolScreen(vm, h, k) }
            }
            vm.toolAsDocument = true; screen("tool-edit") { ToolScreen(vm, h, ToolKind.SPLIT) }
            screen("settings") { SettingsScreen(vm, h) }
            screen("locked") { LockScreen(h) }
            screen("dialog-progress", true) { ProgressDialog(Progress(vm.s(R.string.page_of, 3, 12), 0.25f)) }
            screen("dialog-password", true) { AskText("Τιμολόγιο.pdf", "", vm.s(R.string.open), {}, true) {} }
            screen("dialog-merge", true) { MoveDialog(vm, setOf("d1"), {}) }
            UpdateUi.state = UpdateState.Available(Updater.Release("1.1.0", "• Faster", "", 0))
            screen("dialog-update", true) { UpdateDialog() }
            UpdateUi.state = null
        }
    }
}

@Config(sdk = [35], qualifiers = "el-w320dp-h760dp-xhdpi")
class LayoutCheckGreek : LayoutCheck() { override val lang = "el" }
