package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Pages before and after the table around them is painted away (TRIM_DIR, .ppm) into app/build/trim-out. */
class TrimExport {
    @Test fun export() {
        val dir = System.getProperty("trimDir"); assumeTrue(dir != null)
        val out = File("build/trim-out").apply { deleteRecursively(); mkdirs() }; val log = StringBuilder()
        for (f in File(dir!!).listFiles()!!.filter { it.extension == "ppm" }.sorted()) {
            val img = load(f); val book = f.name.startsWith("book")
            val quad = Detector.exact(img, book)?.quad ?: continue
            val parts = if (book) Book.split(img, quad).let { listOf(it.first to it.bound[0], it.second to it.bound[1]) } else listOf(quad to -1)
            for ((i, p) in parts.withIndex()) {
                val c = Img(img.w, img.h, img.px.copyOf()); val t = System.nanoTime(); val part = Trim.clean(c, p.first, p.second); val ms = (System.nanoTime() - t) / 1_000_000
                val n = "${f.nameWithoutExtension}-$i"; log.append("%s %.4f %d\n".format(java.util.Locale.US, n, part, ms))
                Warp.page(img, p.first, 700).save(File(out, "$n-a.ppm")); Warp.page(c, p.first, 700).save(File(out, "$n-b.ppm"))
            }
        }
        File(out, "log.txt").writeText(log.toString())
    }
}
