package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Finished pages (LOOKS_DIR, .ppm) in every look: app/build/looks-out. */
class LooksExport {
    @Test fun export() {
        val dir = System.getProperty("looksDir"); assumeTrue(dir != null)
        val out = File("build/looks-out").apply { deleteRecursively(); mkdirs() }
        for (f in File(dir!!).listFiles()!!.filter { it.extension == "ppm" }) { val p = load(f); for (l in Filter.entries) { val t = System.nanoTime(); Filters.apply(Img(p.w, p.h, p.px.copyOf()), l).save(File(out, "${f.nameWithoutExtension}-${l.name}.ppm")); println("${f.name} $l ${(System.nanoTime() - t) / 1_000_000} ms") } }
    }
}
