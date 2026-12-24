package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Straightens page pictures (FLAT_DIR, .ppm; names with "-l" or "-r" are bound on that side) into app/build/flat-out. */
class FlattenExport {
    @Test fun export() {
        val dir = System.getProperty("flatDir"); assumeTrue(dir != null)
        val out = File("build/flat-out").apply { deleteRecursively(); mkdirs() }; val log = StringBuilder()
        for (f in File(dir!!).listFiles()!!.filter { it.extension == "ppm" }.sorted()) {
            val p = load(f); val n = f.nameWithoutExtension
            val b = if (n.endsWith("-l")) Flatten.Bound.LEFT else if (n.endsWith("-r")) Flatten.Bound.RIGHT else Flatten.Bound.NONE
            Flatten.find(p, Quad.FULL, 0, b)
            val t = System.nanoTime(); val c = Flatten.find(p, Quad.FULL, 0, b); val ms = (System.nanoTime() - t) / 1_000_000
            log.append("$n $ms ${c?.let { it.top.joinToString(" ") + " | " + it.bottom.joinToString(" ") } ?: "-"}\n")
            if (c != null) Flatten.page(p, Quad.FULL, 3000, 0, c).save(File(out, f.name))
        }
        File(out, "log.txt").writeText(log.toString())
    }
}
