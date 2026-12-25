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

/** store/screenshots: 1 camera, 2 page, 3 documents, 4 PDF tools. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi")
class StoreScreenshots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun store() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val shot = Shooter(rule).apply { outDir = File(System.getProperty("outDir"), "store/screenshots").apply { mkdirs() } }
        val vm = AppVM(rule.activity.application as Application)
        Prefs.setForTest(Settings()); Langs.setForTest(setOf("ell", "eng")); Demo.fill(vm.store)
        vm.taken = 2; vm.cameraDoc = "d1"
        val st = CameraState().apply { quads = listOf(Demo.tilt); picked = true }
        shot.show("en", false, 1f) { CameraControls(vm, Host.None, st) { Image(Demo.photo(Demo.letter).asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }; shot.save("1")
        shot.show("en", false, 1f) { Surface(Modifier.fillMaxSize()) { PageScreen(vm, "d1", "d1p0") } }; shot.save("2")
        shot.show("en", false, 1f) { Surface(Modifier.fillMaxSize()) { HomeScreen(vm, Host.None) } }; shot.save("3")
        shot.show("en", false, 1f) { Surface(Modifier.fillMaxSize()) { ToolsScreen(vm) } }; shot.save("4")
    }
}
