package com.polemarxos.scanleaf

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.Settings
import com.polemarxos.scanleaf.ui.App
import com.polemarxos.scanleaf.ui.AppVM
import com.polemarxos.scanleaf.ui.Host
import com.polemarxos.scanleaf.ui.Screen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xhdpi")
class NavigationTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun settle(ok: () -> Boolean = { true }) { var n = 0; do { rule.mainClock.advanceTimeBy(400); ShadowLooper.idleMainLooper(); Thread.sleep(40) } while ((!ok() || n < 8) && n++ < 400) ; rule.waitForIdle() }

    /** From one document straight to another: nothing of the first may stay on the screen. */
    @Test fun documentToDocument() { jump(0) }
    @Test fun documentToDocumentLater() { jump(3) }

    private fun jump(frames: Int) {
        val vm = AppVM(rule.activity.application as Application)
        Prefs.setForTest(Settings(autoText = false)); Demo.fill(vm.store)
        rule.setContent { com.polemarxos.scanleaf.ui.ScanTheme(com.polemarxos.scanleaf.data.ThemeMode.LIGHT, false) { App(vm, Host.None) } }
        rule.runOnUiThread { vm.open(Screen.Document("d3")) }; settle()
        rule.onAllNodesWithText("Invoice 2026-118").assertCountEquals(1)
        rule.runOnUiThread { vm.splitPage("d3", vm.store.get("d3")!!.pages[0].id) }
        // Left in the very moment the new page starts to appear.
        rule.mainClock.autoAdvance = false
        var n = 0; while (vm.store.get("d3")!!.pages.size < 2 && n++ < 400) { ShadowLooper.idleMainLooper(); Thread.sleep(20) }
        for (k in 0 until frames) rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { vm.home(); vm.open(Screen.Document("d1")) }; settle(); rule.mainClock.autoAdvance = true
        rule.onAllNodesWithText("Invoice 2026-118").assertCountEquals(0)
        rule.onAllNodesWithText("Βεβαίωση συμμετοχής").assertCountEquals(1)
        rule.onAllNodesWithText("2").assertCountEquals(0)
        val s = Shooter(rule); s.save("nav-second-document")
    }
}
