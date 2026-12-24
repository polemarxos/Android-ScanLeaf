package com.polemarxos.scanleaf.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Books (CHAIN_DIR, .ppm) all the way as the app draws them, before and after the page's own outline: app/build/chain-out. */
class ChainExport {
    @Test fun export() {
        val dir = System.getProperty("chainDir"); assumeTrue(dir != null)
        val out = File("build/chain-out").apply { deleteRecursively(); mkdirs() }
        for (f in File(dir!!).listFiles()!!.filter { it.extension == "ppm" }.sorted()) {
            val img = load(f); val one = f.name.startsWith("one"); val whole = Detector.exact(img, !one)?.quad ?: continue
            // "one*": a single page, bound on the left.
            val parts = if (one) Book.Pages(whole, whole, 0) else Book.split(img, whole)
            (if (one) listOf(whole) else listOf(parts.first, parts.second)).forEachIndexed { i, q ->
                Filters.apply(Warp.page(img, q, 900).rotate(parts.turn), Filter.CLEAN).save(File(out, "${f.nameWithoutExtension}-$i-a.ppm"))
                val b = if (one) 3 else parts.bound[i]; val s = Snug.page(img, q, b); val c = Img(img.w, img.h, img.px.copyOf()); Trim.clean(c, s, b)
                val side = when ((b + parts.turn / 90) % 4) { 1 -> Flatten.Bound.RIGHT; 3 -> Flatten.Bound.LEFT; else -> Flatten.Bound.NONE }
                val curve = Flatten.find(c, s, parts.turn, side)
                Filters.apply(if (curve != null) Flatten.page(c, s, 900, parts.turn, curve) else Warp.page(c, s, 900).rotate(parts.turn), Filter.CLEAN).save(File(out, "${f.nameWithoutExtension}-$i-b.ppm"))
            }
        }
    }
}
