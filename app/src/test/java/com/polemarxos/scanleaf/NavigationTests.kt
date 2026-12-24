package com.polemarxos.scanleaf

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.polemarxos.scanleaf.data.Prefs
import com.polemarxos.scanleaf.data.Settings
import com.polemarxos.scanleaf.ui.App
import com.polemarxos.scanleaf.ui.AppVM
import com.polemarxos.scanleaf.ui.Host
import com.polemarxos.scanleaf.ui.Screen
import org.junit.Assert.assertEquals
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

    /** The picture that is tapped opens, whatever page was looked at before, also after swiping, moving and deleting pages. */
    @Test fun tappedPageOpens() {
        val vm = AppVM(rule.activity.application as Application)
        Prefs.setForTest(Settings(autoText = false)); Demo.fill(vm.store)
        val d = vm.store.get("d1")!!
        // Four pages: copies of the first.
        vm.store.edit("d1") { x -> x.copy(pages = (0..3).map { i ->
            if (i == 0) d.pages[0] else d.pages[0].copy(id = "q$i").also { q -> vm.store.photo("d1", d.pages[0].id).copyTo(vm.store.photo("d1", q.id), true); vm.store.result("d1", d.pages[0]).copyTo(vm.store.result("d1", q), true) }
        }) }
        rule.setContent { com.polemarxos.scanleaf.ui.ScanTheme(com.polemarxos.scanleaf.data.ThemeMode.LIGHT, false) { App(vm, Host.None) } }
        rule.runOnUiThread { vm.open(Screen.Document("d1")) }; settle()
        fun name(i: Int, n: Int) = rule.activity.getString(R.string.page_of, i, n)
        fun ids() = vm.store.get("d1")!!.pages.map { it.id }
        fun tap(i: Int) {
            val n = ids().size; val want = ids()[i - 1]
            rule.onNodeWithContentDescription(name(i, n)).performClick(); settle()
            assertEquals(Screen.PageView("d1", want), vm.top)
            rule.onAllNodesWithText(name(i, n)).assertCountEquals(1)
        }
        fun back() { rule.runOnUiThread { vm.back() }; settle() }
        for (i in listOf(1, 3, 2, 4, 1)) { tap(i); back() }
        // Swiped to the next page, then back to the grid.
        tap(2); rule.onRoot().performTouchInput { swipeLeft() }; settle()
        assertEquals(Screen.PageView("d1", ids()[2]), vm.top)
        // The crop screen belongs to the page that is shown, and leads back to it.
        val shown = ids()[2]
        rule.runOnUiThread { vm.open(Screen.Crop("d1", shown)) }; settle(); back()
        rule.onAllNodesWithText(name(3, 4)).assertCountEquals(1); back()
        tap(1); back()
        // Another order.
        rule.runOnUiThread { vm.store.edit("d1") { it.copy(pages = it.pages.reversed()) } }; settle()
        for (i in listOf(4, 1, 3)) { tap(i); back() }
        // The last page deleted while it is shown: the one before it takes its place.
        tap(4); val gone = ids()[3]
        rule.runOnUiThread { vm.deletePages("d1", setOf(gone)) }; settle()
        assertEquals(Screen.PageView("d1", ids()[2]), vm.top); back()
        for (i in listOf(1, 3, 2)) { tap(i); back() }
    }
}
