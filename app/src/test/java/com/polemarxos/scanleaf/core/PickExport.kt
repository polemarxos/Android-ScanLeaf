package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** What three taps on the left and on the right of real photos (PICK_DIR, .ppm) choose: app/build/pick.txt. */
class PickExport {
    @Test fun export() {
        val dir = System.getProperty("pickDir"); assumeTrue(dir != null)
        File("build/pick.txt").printWriter().use { o ->
            for (f in File(dir!!).listFiles()!!.filter { it.extension == "ppm" }.sorted()) {
                val img = load(f); val small = img.shrinkTo(320)
                for (x in listOf(0.27f, 0.73f)) { val p = Picker(); repeat(3) { n ->
                    p.tap(Pt(x, 0.5f)); val t = System.nanoTime(); val q = p.feed(small); val ms = (System.nanoTime() - t) / 1_000_000
                    o.println("${f.nameWithoutExtension} $x $n $ms ${q?.points?.joinToString(" ") { "${it.x} ${it.y}" } ?: "-"}") } }
            }
        }
    }
}
